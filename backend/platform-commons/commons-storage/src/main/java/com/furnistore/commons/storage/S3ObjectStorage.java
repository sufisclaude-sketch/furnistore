package com.furnistore.commons.storage;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Objects;

/** {@link ObjectStoragePort} over the S3 API (AWS SDK v2): MinIO locally and on-prem, Amazon S3 on AWS. */
public class S3ObjectStorage implements ObjectStoragePort {

    private static final Logger log = LoggerFactory.getLogger(S3ObjectStorage.class);

    private final S3Client client;
    private final S3Presigner presigner;
    private final String bucket;

    public S3ObjectStorage(S3Client client, S3Presigner presigner, String bucket) {
        this.client = client;
        this.presigner = presigner;
        this.bucket = Objects.requireNonNull(bucket, "bucket");
    }

    @Override
    public void put(String key, byte[] content, String contentType) {
        call("store", key, () -> client.putObject(request -> request.bucket(bucket).key(key).contentType(contentType)
                .contentLength((long) content.length), RequestBody.fromBytes(content)));
    }

    @Override
    public void delete(String key) {
        call("delete", key, () -> client.deleteObject(request -> request.bucket(bucket).key(key)));
    }

    @Override
    public URI presignedGet(String key, Duration validFor) {
        try {
            return presigner.presignGetObject(request -> request.signatureDuration(validFor)
                    .getObjectRequest(get -> get.bucket(bucket).key(key))).url().toURI();
        } catch (URISyntaxException | SdkException e) {
            throw unavailable("sign a URL for", key, e);
        }
    }

    private void call(String action, String key, Runnable request) {
        try {
            request.run();
        } catch (SdkException e) {
            throw unavailable(action, key, e);
        }
    }

    private static DomainException unavailable(String action, String key, Exception cause) {
        log.warn("Object storage failed to {} {}: {}", action, key, cause.getMessage());
        return new DomainException(CommonErrorCode.SERVICE_UNAVAILABLE, "File storage is unavailable. Try again shortly.", cause);
    }
}
