package com.furnistore.commons.storage;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.storage.upload.UploadInspector;
import com.furnistore.commons.test.FurniStoreMinio;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The S3 adapter against real MinIO (the pinned Chainguard image): store, presigned read, delete. */
@SpringBootTest(classes = S3ObjectStorageIT.Config.class, webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "furnistore.storage.max-upload-size=2MB")
class S3ObjectStorageIT {

    static final String BUCKET = "furnistore-storage-test";

    @Configuration
    @ImportAutoConfiguration(StorageAutoConfiguration.class)
    static class Config {
    }

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        FurniStoreMinio.register(registry, BUCKET);
    }

    @Autowired
    ObjectStoragePort storage;

    @Autowired
    UploadInspector inspector;

    final HttpClient http = HttpClient.newHttpClient();

    @Test
    void shouldStoreServeThroughAPresignedUrlAndDelete() throws Exception {
        String key = "tenants/" + UUID.randomUUID() + "/products/" + UUID.randomUUID() + "/images/a.png";
        byte[] content = "not really a png".getBytes(StandardCharsets.UTF_8);

        storage.put(key, content, "image/png");
        URI url = storage.presignedGet(key, Duration.ofMinutes(5));
        HttpResponse<byte[]> response = http.send(HttpRequest.newBuilder(url).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo(content);
        assertThat(response.headers().firstValue("Content-Type")).contains("image/png");
        assertThat(url.getQuery()).contains("X-Amz-Expires=300");

        storage.delete(key);
        storage.delete(key);
        assertThat(FurniStoreMinio.object(BUCKET, key)).isEmpty();
        assertThat(http.send(HttpRequest.newBuilder(url).GET().build(), HttpResponse.BodyHandlers.discarding())
                .statusCode()).isEqualTo(404);
    }

    @Test
    void shouldRefuseAnUnsignedRead() throws Exception {
        String key = "tenants/" + UUID.randomUUID() + "/secret.png";
        storage.put(key, new byte[]{1, 2, 3}, "image/png");
        URI signed = storage.presignedGet(key, Duration.ofMinutes(1));
        URI unsigned = new URI(signed.getScheme(), null, signed.getHost(), signed.getPort(), signed.getPath(), null, null);

        assertThat(http.send(HttpRequest.newBuilder(unsigned).GET().build(), HttpResponse.BodyHandlers.discarding())
                .statusCode()).isEqualTo(403);
    }

    @Test
    void shouldTakeTheUploadLimitFromConfiguration() {
        assertThat(inspector.maxBytes()).isEqualTo(2L * 1024 * 1024);
    }

    @Autowired
    S3Client client;

    @Autowired
    S3Presigner presigner;

    @Test
    void shouldReportStorageFailuresAsServiceUnavailable() {
        var missingBucket = new S3ObjectStorage(client, presigner, "missing-" + UUID.randomUUID());

        assertThatThrownBy(() -> missingBucket.put("x", new byte[]{1}, "image/png"))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.SERVICE_UNAVAILABLE));
    }
}
