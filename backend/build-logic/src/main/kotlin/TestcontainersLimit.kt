import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters

/**
 * Shared build service that lets only one Testcontainers integration-test suite run at a time across
 * all projects, so parallel builds do not start a dozen containers at once (Docker memory on laptops
 * and CI runners). Unit tests stay fully parallel.
 */
abstract class TestcontainersLimit : BuildService<BuildServiceParameters.None>
