// Edge gateway and (from Step 2) BFF for the web app.
plugins {
    id("furnistore.spring-boot-conventions")
}

dependencies {
    implementation(libs.spring.cloud.starter.gateway.server.webmvc)
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.spring.boot.starter.opentelemetry)
    implementation(libs.springdoc.webmvc.ui)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.jackson.databind)
}
