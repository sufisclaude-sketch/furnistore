// Shared Java setup for every FurniStore project: JDK 25 toolchain, BOMs, compiler flags,
// unit + integration test suites, and the JaCoCo coverage gate from CLAUDE.md.

plugins {
    java
    jacoco
    id("io.spring.dependency-management")
}

group = "com.furnistore"
version = "0.1.0-SNAPSHOT"

val libs = the<VersionCatalogsExtension>().named("libs")
fun version(alias: String): String = libs.findVersion(alias).get().requiredVersion
fun bom(alias: String): String = libs.findLibrary(alias).get().get().let { "${it.module}:${it.versionConstraint.requiredVersion}" }

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(version("java"))
    }
}

dependencyManagement {
    imports {
        mavenBom(bom("spring-boot-bom"))
        mavenBom(bom("spring-cloud-bom"))
        mavenBom(bom("spring-modulith-bom"))
        mavenBom(bom("springdoc-bom"))
        mavenBom(bom("aws-sdk-bom"))
    }
    // Security overrides of transitive versions; reasons and versions in libs.versions.toml.
    dependencies {
        dependency("at.yawk.lz4:lz4-java:${version("lz4-java")}")
        dependency("org.xerial.snappy:snappy-java:${version("snappy-java")}")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all,-processing,-serial"))
}

// Unit tests: src/test (no Docker). Integration tests with Testcontainers: src/integrationTest (*IT).
testing {
    suites {
        val test = getByName<JvmTestSuite>("test") {
            useJUnitJupiter()
        }
        register<JvmTestSuite>("integrationTest") {
            useJUnitJupiter()
            dependencies {
                implementation(project())
            }
            targets.all {
                testTask.configure {
                    shouldRunAfter(test)
                }
            }
        }
    }
}

configurations {
    named("integrationTestImplementation") { extendsFrom(configurations.testImplementation.get()) }
    named("integrationTestRuntimeOnly") { extendsFrom(configurations.testRuntimeOnly.get()) }
}

tasks.withType<Test>().configureEach {
    // Testcontainers needs Docker; tests must not depend on a developer's local .env
    systemProperty("user.timezone", "UTC")
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

jacoco {
    toolVersion = version("jacoco")
}

val testcontainersLimit = gradle.sharedServices.registerIfAbsent("testcontainers", TestcontainersLimit::class) {
    maxParallelUsages = 1
}

val integrationTest = tasks.named<Test>("integrationTest") {
    usesService(testcontainersLimit)
}
val coverageData = fileTree(layout.buildDirectory) { include("jacoco/*.exec") }

tasks.jacocoTestReport {
    dependsOn(tasks.test, integrationTest)
    executionData(coverageData)
    reports {
        xml.required = true
        html.required = true
    }
}

// Coverage gate: >= 80% lines on domain and application (service) layers, and on commons-core.
tasks.jacocoTestCoverageVerification {
    dependsOn(tasks.test, integrationTest)
    executionData(coverageData)
    violationRules {
        rule {
            element = "PACKAGE"
            includes = listOf("*.domain*", "*.application*", "com.furnistore.commons.core*")
            limit {
                counter = "LINE"
                value = "COVEREDRATIO"
                minimum = "0.80".toBigDecimal()
            }
        }
    }
}

tasks.check {
    dependsOn(integrationTest, tasks.jacocoTestReport, tasks.jacocoTestCoverageVerification)
}
