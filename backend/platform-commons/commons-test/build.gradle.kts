// Shared test support: pinned container images, Testcontainers configuration and service smoke tests.
// Used as integrationTestImplementation(project(":platform-commons:commons-test")).

plugins {
    id("furnistore.library-conventions")
}

dependencies {
    api(libs.spring.boot.starter.test)
    api(libs.spring.boot.testcontainers)
    api(libs.testcontainers.junit.jupiter)
    api(libs.testcontainers.postgresql)
    api(libs.jackson.databind)
}
