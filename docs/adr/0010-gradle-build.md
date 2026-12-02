# ADR-0010: Gradle (Kotlin DSL) as the backend build tool

- Status: Accepted (2026-12-02, product owner decision; replaces "Maven multi-module" in the original brief)
- Date: 2026-12-02

## Context

The brief asked for a Maven multi-module build. During Step 1 the product owner asked to use
Gradle instead. The build must pin the Java 25 toolchain, share one set of versions across about
ten projects, separate unit tests from Testcontainers integration tests, enforce a coverage gate,
and produce an SBOM and dependency-vulnerability report in CI.

## Decision

1. **Gradle 9.9.3** through the wrapper (`backend/gradlew`). The wrapper jar and the distribution
   are pinned by SHA-256 (`gradle-wrapper.properties`); CI validates the wrapper jar.
2. **Kotlin DSL** for all build scripts.
3. **One version catalog**, `backend/gradle/libs.versions.toml`. No version strings in build scripts.
   BOMs (Spring Boot, Spring Cloud, Spring Modulith, springdoc) are imported with the Spring
   `io.spring.dependency-management` plugin, so most libraries in the catalog have no version.
4. **Convention plugins** in the included build `backend/build-logic`:
   - `furnistore.java-conventions`: JDK 25 toolchain, BOMs, compiler flags, `test` and
     `integrationTest` JVM test suites, JaCoCo report and coverage gate wired into `check`.
   - `furnistore.library-conventions`: `java-library` for platform-commons.
   - `furnistore.spring-boot-conventions`: Spring Boot plugin and build info for runnable apps.
5. **Toolchains**: Gradle itself runs on any JDK 17+; code compiles and tests run on JDK 25. The
   foojay resolver downloads a JDK 25 when a machine or CI runner has none.
6. **Test layout**: `src/test/java` for unit tests (no Docker); `src/integrationTest/java` for
   Testcontainers tests named `*IT`. `./gradlew check` runs both plus the coverage gate.
7. Build cache, parallel execution and the configuration cache are on (`gradle.properties`).

## Consequences

- `./gradlew check` replaces `mvn verify` everywhere (CLAUDE.md, CI, Definition of Done).
- Country tax plug-ins (ADR-0007) become Gradle subprojects.
- Plugins used in CI must stay compatible with the configuration cache; if one is not, that task
  runs with `--no-configuration-cache` and the reason is noted. Known case: the OWASP
  Dependency-Check plugin 13.0.0 resolves other projects' dependencies while it runs, which breaks
  under the configuration cache and parallel execution, so `dependencyCheckAggregate` runs with
  `--no-configuration-cache --no-parallel` (and is marked `notCompatibleWithConfigurationCache`).
- `springdoc-openapi-gradle-plugin` replaces `springdoc-openapi-maven-plugin` for exporting specs
  (Step 6).

## Alternatives considered

- **Maven** (original brief): simpler model and very common in Spring teams, but sharing build
  logic across projects is clumsier and incremental builds are slower.
- **Groovy DSL**: less typing, but no IDE type-checking of build scripts.
