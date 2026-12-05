// Transactional outbox for every service that publishes events: Spring Modulith event publication
// registry (JDBC, same transaction as the business change) externalized to Kafka with CloudEvents
// headers (CLAUDE.md "Messaging", ADR-0003).

plugins {
    id("furnistore.library-conventions")
}

dependencies {
    api(project(":platform-commons:commons-data"))
    api(libs.spring.modulith.events.api)
    api(libs.spring.boot.starter.kafka)
    implementation(libs.spring.modulith.events.jdbc)
    implementation(libs.spring.modulith.events.jackson)
    implementation(libs.spring.modulith.events.kafka)

    testImplementation(libs.spring.boot.starter.test)
    integrationTestImplementation(project(":platform-commons:commons-test"))
    integrationTestRuntimeOnly(libs.postgresql)
    integrationTestRuntimeOnly(libs.flyway.database.postgresql)
}
