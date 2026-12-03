// Tenant-aware persistence for every service: Row-Level Security hook, TenantScopedEntity, audit log.

plugins {
    id("furnistore.library-conventions")
}

dependencies {
    api(project(":platform-commons:commons-security"))
    api(libs.spring.boot.starter.data.jpa)
    api(libs.spring.boot.starter.flyway)
    api(libs.jackson.databind)

    integrationTestImplementation(project(":platform-commons:commons-test"))
    integrationTestRuntimeOnly(libs.postgresql)
    integrationTestRuntimeOnly(libs.flyway.database.postgresql)
}
