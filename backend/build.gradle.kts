// Root project: supply-chain tooling that works across all subprojects.
// Run in CI:  ./gradlew cyclonedxBom          -> build/reports/cyclonedx/ (SBOM)
//             ./gradlew --no-configuration-cache --no-parallel dependencyCheckAggregate
//                                             -> build/reports/dependency-check/dependency-check-report.{html,sarif}
//
// The Dependency-Check plugin (13.0.0) resolves every project's dependencies while it runs, which
// Gradle's configuration cache and parallel execution do not allow, so that one task must run with
// both turned off (CI does this; see ADR-0010).

plugins {
    alias(libs.plugins.cyclonedx)
    alias(libs.plugins.dependency.check)
}

dependencyCheck {
    failBuildOnCVSS = 7.0f
    formats = listOf("HTML", "SARIF")
    scanConfigurations = listOf("runtimeClasspath")
    nvd {
        // Required by plugin 13.x: it cannot download NVD data without a key. Never set an empty string.
        System.getenv("NVD_API_KEY")?.takeIf { it.isNotBlank() }?.let { apiKey = it }
    }

    // Scan what ships. commons-test is test tooling (Testcontainers + docker-java) used only by the
    // integrationTest suites; it is never on a service's or the gateway's runtime classpath.
    // Accepted risk, reviewed 2026-12-03: docker-java-transport-zerodep 3.7.1 (newest, via
    // Testcontainers 2.0.5) shades httpclient5 5.5.1 / httpcore5 5.3.6, affected by CVE-2026-71290,
    // CVE-2026-54399 and CVE-2026-54428. Used only by tests talking to the local Docker daemon.
    // Re-check when Testcontainers or docker-java release an update (see CLAUDE.md "Accepted findings").
    skipProjects = listOf(":platform-commons:commons-test")

    analyzers {
        // No .NET assemblies in this codebase; the analyzer only warns that dotnet is missing.
        assemblyEnabled = false
        // Sonatype OSS Index now requires a registered token; NVD already covers Maven artifacts.
        ossIndexEnabled = false
    }
}

tasks.named("dependencyCheckAggregate") {
    notCompatibleWithConfigurationCache("Dependency-Check resolves other projects' configurations at execution time")
    doFirst {
        if (System.getenv("NVD_API_KEY").isNullOrBlank()) {
            throw GradleException(
                "NVD_API_KEY is not set. Get a free key at https://nvd.nist.gov/developers/request-an-api-key " +
                    "and set it in this terminal (not in .env) before running dependencyCheckAggregate."
            )
        }
    }
}
