package com.furnistore.commons.storage;

import com.furnistore.commons.storage.upload.MalwareScanner;
import com.furnistore.commons.storage.upload.NoOpMalwareScanner;
import com.furnistore.commons.storage.upload.UploadInspector;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.time.Duration;

/**
 * Object storage for a service that sets {@code furnistore.storage.bucket}: an S3 client with the
 * service's own credentials (or the pod's IAM role on AWS), the presigner, {@link ObjectStoragePort}
 * and the {@link UploadInspector}. Buckets, users and policies are created by infrastructure, never here.
 */
@AutoConfiguration
@ConditionalOnProperty("furnistore.storage.bucket")
@EnableConfigurationProperties(StorageProperties.class)
public class StorageAutoConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    S3Client s3Client(StorageProperties properties) {
        var builder = S3Client.builder()
                .region(Region.of(properties.region()))
                .credentialsProvider(credentials(properties))
                .serviceConfiguration(s3Configuration(properties))
                .httpClientBuilder(Apache5HttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(2))
                        .socketTimeout(Duration.ofSeconds(30)));
        if (properties.endpoint() != null) {
            builder.endpointOverride(properties.endpoint());
        }
        return builder.build();
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    S3Presigner s3Presigner(StorageProperties properties) {
        var builder = S3Presigner.builder()
                .region(Region.of(properties.region()))
                .credentialsProvider(credentials(properties))
                .serviceConfiguration(s3Configuration(properties));
        var endpoint = properties.publicEndpoint() != null ? properties.publicEndpoint() : properties.endpoint();
        if (endpoint != null) {
            builder.endpointOverride(endpoint);
        }
        return builder.build();
    }

    @Bean
    @ConditionalOnMissingBean
    ObjectStoragePort objectStorage(S3Client client, S3Presigner presigner, StorageProperties properties) {
        return new S3ObjectStorage(client, presigner, properties.bucket());
    }

    @Bean
    @ConditionalOnMissingBean
    MalwareScanner malwareScanner() {
        return new NoOpMalwareScanner();
    }

    @Bean
    @ConditionalOnMissingBean
    UploadInspector uploadInspector(StorageProperties properties, MalwareScanner scanner) {
        return new UploadInspector(properties.maxUploadSize().toBytes(), scanner);
    }

    private static S3Configuration s3Configuration(StorageProperties properties) {
        return S3Configuration.builder().pathStyleAccessEnabled(properties.pathStyleAccess()).build();
    }

    private static AwsCredentialsProvider credentials(StorageProperties properties) {
        if (properties.accessKey() != null && !properties.accessKey().isBlank()) {
            return StaticCredentialsProvider.create(AwsBasicCredentials.create(properties.accessKey(), properties.secretKey()));
        }
        return DefaultCredentialsProvider.builder().build();
    }
}
