pluginManagement {
    includeBuild("build-logic")
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    // Downloads a JDK 25 toolchain automatically on machines (and CI runners) that do not have one.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

rootProject.name = "furnistore-backend"

include(
    "platform-commons:commons-core",
    "platform-commons:commons-web",
    "platform-commons:commons-security",
    "platform-commons:commons-data",
    "platform-commons:commons-messaging",
    "platform-commons:commons-storage",
    "platform-commons:commons-test",
    "api-gateway",
    "tenant-service",
    "catalog-service",
    "inventory-service",
    "billing-service",
)
