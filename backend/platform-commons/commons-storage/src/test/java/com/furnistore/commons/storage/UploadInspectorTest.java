package com.furnistore.commons.storage;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.storage.upload.FileType;
import com.furnistore.commons.storage.upload.MalwareScanner;
import com.furnistore.commons.storage.upload.NoOpMalwareScanner;
import com.furnistore.commons.storage.upload.UploadInspector;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UploadInspectorTest {

    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13};
    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16};
    static final byte[] WEBP = {'R', 'I', 'F', 'F', 36, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};
    static final Set<FileType> IMAGES = EnumSet.allOf(FileType.class);

    final UploadInspector inspector = new UploadInspector(1024, new NoOpMalwareScanner());

    @Test
    void shouldRecogniseImagesByTheirContent() {
        assertThat(FileType.detect(PNG)).contains(FileType.PNG);
        assertThat(FileType.detect(JPEG)).contains(FileType.JPEG);
        assertThat(FileType.detect(WEBP)).contains(FileType.WEBP);
        assertThat(FileType.WEBP.mediaType()).isEqualTo("image/webp");
        assertThat(FileType.JPEG.extension()).isEqualTo("jpg");
    }

    @Test
    void shouldAcceptAnAcceptedType_andReportThatItWasNotScanned() {
        var upload = inspector.inspect(PNG, IMAGES);

        assertThat(upload.type()).isEqualTo(FileType.PNG);
        assertThat(upload.scan()).isEqualTo(MalwareScanner.Verdict.NOT_SCANNED);
        assertThat(upload.content()).isSameAs(PNG);
    }

    @Test
    void shouldRejectContentThatIsNotAnImage_whateverItIsCalled() {
        byte[] executable = {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0};
        byte[] text = "<svg onload=alert(1)>".getBytes(StandardCharsets.UTF_8);
        byte[] riffButNotWebp = {'R', 'I', 'F', 'F', 36, 0, 0, 0, 'W', 'A', 'V', 'E'};

        for (byte[] content : new byte[][]{executable, text, riffButNotWebp, {(byte) 0xFF}}) {
            assertThatThrownBy(() -> inspector.inspect(content, IMAGES))
                    .isInstanceOfSatisfying(DomainException.class,
                            e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNSUPPORTED_MEDIA_TYPE));
        }
    }

    @Test
    void shouldRejectATypeThatIsNotAcceptedHere() {
        assertThatThrownBy(() -> inspector.inspect(WEBP, EnumSet.of(FileType.PNG, FileType.JPEG)))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNSUPPORTED_MEDIA_TYPE));
    }

    @Test
    void shouldRejectEmptyAndTooLargeFiles() {
        byte[] large = Arrays.copyOf(PNG, 1025);

        assertThatThrownBy(() -> inspector.inspect(new byte[0], IMAGES))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.VALIDATION_FAILED));
        assertThatThrownBy(() -> inspector.inspect(large, IMAGES))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.PAYLOAD_TOO_LARGE));
        assertThat(inspector.maxBytes()).isEqualTo(1024);
    }

    @Test
    void shouldRejectWhatTheScannerFindsInfected() {
        var strict = new UploadInspector(1024, content -> MalwareScanner.Verdict.INFECTED);

        assertThatThrownBy(() -> strict.inspect(PNG, IMAGES))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.BUSINESS_RULE_VIOLATION));
    }
}
