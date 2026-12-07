package com.furnistore.commons.storage.upload;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;

import java.util.Set;

/**
 * Checks an upload before it is stored (CLAUDE.md security rule 5): not empty, not larger than the
 * limit, content really one of the accepted types (magic bytes; the file name and the declared
 * content type are ignored), and not rejected by the malware scanner.
 */
public class UploadInspector {

    /** What was accepted: the detected type and the scan verdict. */
    public record InspectedUpload(byte[] content, FileType type, MalwareScanner.Verdict scan) {
    }

    private final long maxBytes;
    private final MalwareScanner scanner;

    public UploadInspector(long maxBytes, MalwareScanner scanner) {
        this.maxBytes = maxBytes;
        this.scanner = scanner;
    }

    public long maxBytes() {
        return maxBytes;
    }

    public InspectedUpload inspect(byte[] content, Set<FileType> accepted) {
        if (content.length == 0) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "The file is empty.");
        }
        if (content.length > maxBytes) {
            throw new DomainException(CommonErrorCode.PAYLOAD_TOO_LARGE,
                    "The file is larger than " + maxBytes / (1024 * 1024) + " MB.");
        }
        FileType type = FileType.detect(content).filter(accepted::contains).orElseThrow(() -> new DomainException(
                CommonErrorCode.UNSUPPORTED_MEDIA_TYPE, "The file must be one of: " + accepted + "."));
        MalwareScanner.Verdict verdict = scanner.scan(content);
        if (verdict == MalwareScanner.Verdict.INFECTED) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, "The file was rejected by the malware scan.");
        }
        return new InspectedUpload(content, type, verdict);
    }
}
