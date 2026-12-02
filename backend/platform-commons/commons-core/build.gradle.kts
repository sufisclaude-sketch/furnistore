// Framework-free building blocks: Money, error codes, domain exceptions.

plugins {
    id("furnistore.library-conventions")
}

dependencies {
    // Annotations only, so value types can carry JSON and OpenAPI hints without a framework.
    api(libs.jackson.annotations)
    api(libs.swagger.annotations)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.jackson.databind)
}
