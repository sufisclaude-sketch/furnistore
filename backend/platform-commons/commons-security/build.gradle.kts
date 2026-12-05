// Security for every service: JWT resource server, TenantContext, permissions, branch scope, MFA policy.

plugins {
    id("furnistore.library-conventions")
}

dependencies {
    api(project(":platform-commons:commons-web"))
    api(libs.spring.boot.starter.security.oauth2.resource.server)
    implementation(libs.caffeine)
    compileOnly(libs.spring.boot.starter.actuator)
    compileOnly("org.springframework.kafka:spring-kafka")

    testImplementation(project(":platform-commons:commons-test"))
    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.starter.webmvc.test)
    testImplementation(libs.spring.boot.starter.security.test)
    testImplementation(libs.spring.boot.starter.actuator)
    integrationTestImplementation(libs.spring.boot.starter.kafka)
}
