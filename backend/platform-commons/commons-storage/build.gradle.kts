// Object storage for every service that keeps files (product images, invoice PDFs): an S3-API port
// implemented with the AWS SDK v2 (MinIO locally and on-prem, Amazon S3 on AWS), plus upload checks
// (magic bytes, size, malware-scan hook). ADR-0009.

plugins {
    id("furnistore.library-conventions")
}

dependencies {
    api(project(":platform-commons:commons-core"))
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    implementation(libs.aws.s3) {
        // Synchronous client only: no Netty on the classpath (smaller attack surface).
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
    }
    implementation(libs.aws.apache5.client)

    testImplementation(libs.spring.boot.starter.test)
    integrationTestImplementation(project(":platform-commons:commons-test"))
    integrationTestImplementation(libs.testcontainers.minio)
}
