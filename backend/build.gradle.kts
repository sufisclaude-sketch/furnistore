// Root project: supply-chain tooling that works across all subprojects.
// Run in CI:  ./gradlew cyclonedxBom          -> build/reports/cyclonedx/ (SBOM)
//             ./gradlew dependencyCheckAggregate (needs NVD_API_KEY)

plugins {
    alias(libs.plugins.cyclonedx)
    alias(libs.plugins.dependency.check)
}

dependencyCheck {
    failBuildOnCVSS = 7.0f
    formats = listOf("HTML", "SARIF")
    scanConfigurations = listOf("runtimeClasspath")
    nvd {
        apiKey = System.getenv("NVD_API_KEY") ?: ""
    }
}
