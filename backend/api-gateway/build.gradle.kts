// Edge gateway and BFF for the web app: OAuth2 login with a server-side session (Redis), token relay,
// bearer pass-through for the mobile app, CSRF, security headers and per-user/per-tenant rate limits.
plugins {
    id("furnistore.spring-boot-conventions")
}

dependencies {
    implementation(project(":platform-commons:commons-security"))
    implementation(libs.spring.cloud.starter.gateway.server.webmvc)
    implementation(libs.spring.boot.starter.security.oauth2.client)
    implementation(libs.spring.boot.starter.session.data.redis)
    implementation(libs.bucket4j.core)
    implementation(libs.bucket4j.lettuce)
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.spring.boot.starter.opentelemetry)
    implementation(libs.springdoc.webmvc.ui)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(project(":platform-commons:commons-test"))
    integrationTestImplementation(project(":platform-commons:commons-test"))
    integrationTestImplementation(libs.spring.boot.starter.security.test)
    integrationTestImplementation(libs.spring.boot.starter.webmvc.test)
}
