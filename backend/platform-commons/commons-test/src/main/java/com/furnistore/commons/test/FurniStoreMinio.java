package com.furnistore.commons.test;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.MinIOContainer;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

import java.net.URI;
import java.util.Optional;

/**
 * One MinIO per test JVM, the same pinned Chainguard image as local development (ADR-0009).
 * <pre>
 * &#64;DynamicPropertySource
 * static void storage(DynamicPropertyRegistry registry) { FurniStoreMinio.register(registry, "furnistore-catalog"); }
 * </pre>
 * Tests use the root user; real installations give each service its own user limited to its bucket.
 */
public final class FurniStoreMinio {

    private static final MinIOContainer CONTAINER = new MinIOContainer(
            DockerImageName.parse(TestImages.MINIO).asCompatibleSubstituteFor("minio/minio"));

    static {
        CONTAINER.start();
    }

    private FurniStoreMinio() {
    }

    /** Creates {@code bucket} if missing and points {@code furnistore.storage.*} at it. */
    public static void register(DynamicPropertyRegistry registry, String bucket) {
        createBucket(bucket);
        registry.add("furnistore.storage.endpoint", CONTAINER::getS3URL);
        registry.add("furnistore.storage.access-key", CONTAINER::getUserName);
        registry.add("furnistore.storage.secret-key", CONTAINER::getPassword);
        registry.add("furnistore.storage.bucket", () -> bucket);
    }

    public static void createBucket(String bucket) {
        try (S3Client client = client()) {
            if (client.listBuckets().buckets().stream().noneMatch(b -> b.name().equals(bucket))) {
                client.createBucket(request -> request.bucket(bucket));
            }
        }
    }

    /** The stored bytes, or empty if the object does not exist. */
    public static Optional<byte[]> object(String bucket, String key) {
        try (S3Client client = client()) {
            return Optional.of(client.getObject(request -> request.bucket(bucket).key(key),
                    ResponseTransformer.toBytes()).asByteArray());
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }

    private static S3Client client() {
        return S3Client.builder()
                .endpointOverride(URI.create(CONTAINER.getS3URL()))
                .region(Region.US_EAST_1)
                .forcePathStyle(true)
                .httpClientBuilder(Apache5HttpClient.builder())
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(CONTAINER.getUserName(), CONTAINER.getPassword())))
                .build();
    }
}
