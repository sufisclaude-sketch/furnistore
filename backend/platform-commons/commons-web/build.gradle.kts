// Auto-configuration for every HTTP service: RFC 9457 errors and OpenAPI conventions.

plugins {
    id("furnistore.library-conventions")
}

dependencies {
    api(project(":platform-commons:commons-core"))
    api(libs.spring.boot.starter.webmvc)
    api(libs.spring.boot.starter.validation)
    api(libs.springdoc.webmvc.api)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.starter.webmvc.test)
}
