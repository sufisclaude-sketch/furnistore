package com.furnistore.commons.storage;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

import java.net.URI;
import java.time.Duration;

/**
 * {@code furnistore.storage.*}. Storage is on when {@code bucket} is set.
 *
 * @param bucket          the service's bucket, e.g. {@code furnistore-catalog}
 * @param endpoint        S3 API endpoint the service talks to; empty on AWS (regional S3 endpoint)
 * @param publicEndpoint  base of presigned URLs handed to browsers and apps when it differs from
 *                        {@code endpoint} (e.g. the service reaches {@code http://minio:9000}, a browser
 *                        {@code https://files.example.com}); defaults to {@code endpoint}
 * @param region          signing region (MinIO accepts any)
 * @param accessKey       the service's own storage user; empty on AWS (IAM role of the pod)
 * @param secretKey       its secret
 * @param pathStyleAccess {@code bucket} in the path instead of the host name; needed for MinIO
 * @param maxUploadSize   largest accepted upload
 */
@ConfigurationProperties("furnistore.storage")
public record StorageProperties(
        @Nullable String bucket,
        @Nullable URI endpoint,
        @Nullable URI publicEndpoint,
        @DefaultValue("us-east-1") String region,
        @Nullable String accessKey,
        @Nullable String secretKey,
        @DefaultValue("true") boolean pathStyleAccess,
        @DefaultValue("5MB") DataSize maxUploadSize,
        @DefaultValue("5m") Duration presignedUrlLifetime) {
}
