// Shared test support: pinned container images, PostgreSQL with production-like roles, an in-process
// identity server for signed test tokens, architecture rules and service smoke tests.
// Used as testImplementation / integrationTestImplementation(project(":platform-commons:commons-test")).

plugins {
    id("furnistore.library-conventions")
}

dependencies {
    api(libs.spring.boot.starter.test)
    api(libs.spring.boot.testcontainers)
    api(libs.testcontainers.junit.jupiter)
    api(libs.testcontainers.postgresql)
    api(libs.testcontainers.kafka)
    api(libs.testcontainers.minio)
    api(libs.aws.s3) {
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
    }
    api(libs.aws.apache5.client)
    api("org.apache.kafka:kafka-clients")
    api(libs.jackson.databind)
    api(libs.spring.security.oauth2.jose)
    api(libs.archunit.junit5)
    api("org.springframework.boot:spring-boot-starter-webmvc")
    api("org.springframework.security:spring-security-core")
    api("jakarta.persistence:jakarta.persistence-api")
}
