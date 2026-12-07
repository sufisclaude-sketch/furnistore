// FurniStore Catalog API
plugins {
    id("furnistore.spring-boot-conventions")
}

dependencies {
    implementation(project(":platform-commons:commons-data"))
    implementation(project(":platform-commons:commons-messaging"))
    implementation(project(":platform-commons:commons-storage"))
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.spring.boot.starter.data.jpa)
    implementation(libs.spring.boot.starter.flyway)
    implementation(libs.spring.boot.starter.opentelemetry)
    implementation(libs.springdoc.webmvc.ui)
    implementation(libs.mapstruct)
    annotationProcessor(libs.mapstruct.processor)
    runtimeOnly(libs.flyway.database.postgresql)
    runtimeOnly(libs.postgresql)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(project(":platform-commons:commons-test"))
    integrationTestImplementation(project(":platform-commons:commons-test"))
}
