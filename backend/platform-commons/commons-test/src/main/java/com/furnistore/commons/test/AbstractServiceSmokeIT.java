package com.furnistore.commons.test;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Smoke and security baseline every service inherits. Starts the real application against
 * PostgreSQL 18 (connected as the non-owner app role) and the in-process identity server, and checks:
 * Flyway, the schema guard for Row-Level Security, health on the management port only, OpenAPI
 * conventions, and that {@code /api/**} needs a valid token with exactly one tenant.
 *
 * <p>Subclasses add {@code @ContextConfiguration(classes = TheServiceApplication.class)}.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "management.server.port=0",
                "springdoc.api-docs.enabled=true"
        })
@ActiveProfiles("test")
public abstract class AbstractServiceSmokeIT {

    protected static final TestIdentityServer IDENTITY = TestIdentityServer.shared();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        FurniStorePostgres.register(registry);
        IDENTITY.register(registry);
    }

    @Value("${local.server.port}")
    protected int port;

    @Value("${local.management.port}")
    protected int managementPort;

    @Autowired
    protected DataSource dataSource;

    @Test
    void shouldRunFlywayBaseline() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            assertThat(count(statement, "select count(*) from flyway_schema_history where version = '1' and success"))
                    .as("service V1 baseline applied").isEqualTo(1);
            assertThat(count(statement, "select count(*) from flyway_platform_history where version = '1' and success"))
                    .as("platform V1 (audit_log) applied").isEqualTo(1);
            assertThat(count(statement, "select count(*) from pg_extension where extname = 'pgcrypto'"))
                    .as("pgcrypto installed").isEqualTo(1);
        }
    }

    /** CLAUDE.md security rule 1 and ADR-0001, checked against the real schema. */
    @Test
    void shouldForceRowLevelSecurityOnEveryTenantTable() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            List<String> unprotected = new ArrayList<>();
            try (ResultSet rs = statement.executeQuery("""
                    select c.relname
                    from pg_class c
                    join pg_namespace n on n.oid = c.relnamespace
                    join pg_attribute a on a.attrelid = c.oid and a.attname = 'tenant_id' and not a.attisdropped
                    where n.nspname = 'public' and c.relkind in ('r', 'p')
                      and (not c.relrowsecurity or not c.relforcerowsecurity
                           or not exists (select 1 from pg_policy p where p.polrelid = c.oid))
                    """)) {
                while (rs.next()) {
                    unprotected.add(rs.getString(1));
                }
            }
            assertThat(unprotected).as("tenant tables without enabled+forced RLS and a policy").isEmpty();
            assertThat(count(statement, "select count(*) from pg_tables where schemaname = 'public' and tablename = 'audit_log'"))
                    .as("audit_log exists").isEqualTo(1);
        }
    }

    @Test
    void shouldConnectAsNonOwnerRoleWithoutRlsBypass() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            assertThat(count(statement, "select count(*) from pg_roles where rolname = current_user "
                    + "and (rolsuper or rolbypassrls)")).as("app role is superuser or bypasses RLS").isZero();
            assertThat(count(statement, "select count(*) from pg_tables where schemaname = 'public' "
                    + "and tableowner = current_user")).as("tables owned by the app role").isZero();
        }
    }

    @Test
    void shouldReportHealthOnManagementPortOnly() throws Exception {
        HttpResponse<String> management = get(managementPort, "/actuator/health", null);
        assertThat(management.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(management.body()).path("status").asString()).isEqualTo("UP");
        assertThat(get(port, "/actuator/health", null).statusCode())
                .as("actuator must not be reachable on the API port").isEqualTo(404);
    }

    @Test
    void shouldPublishOpenApiWithSharedConventions() throws Exception {
        HttpResponse<String> response = get(port, "/v3/api-docs/all", null);
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode spec = JSON.readTree(response.body());
        assertThat(spec.path("openapi").asString()).startsWith("3.1");
        assertThat(spec.path("components").path("securitySchemes").has("keycloak")).isTrue();
        assertThat(spec.path("components").path("securitySchemes").has("bearer-jwt")).isTrue();
        assertThat(spec.path("components").path("schemas").has("Problem")).isTrue();
    }

    @Test
    void shouldRejectApiCallsWithoutToken() throws Exception {
        assertProblem(get(port, "/api/v1/does-not-exist", null), 401, "UNAUTHENTICATED");
    }

    @Test
    void shouldRejectInvalidTokens() throws Exception {
        UUID tenant = UUID.randomUUID();
        assertProblem(get(port, "/api/v1/does-not-exist",
                IDENTITY.token().tenant("t", tenant).signedWithUnknownKey().build()), 401, "UNAUTHENTICATED");
        assertProblem(get(port, "/api/v1/does-not-exist",
                IDENTITY.token().tenant("t", tenant).expiresAt(java.time.Instant.now().minusSeconds(120)).build()),
                401, "UNAUTHENTICATED");
        assertProblem(get(port, "/api/v1/does-not-exist",
                IDENTITY.token().tenant("t", tenant).issuer("http://evil.example/realms/test").build()),
                401, "UNAUTHENTICATED");
    }

    @Test
    void shouldRequireExactlyOneTenant() throws Exception {
        assertProblem(get(port, "/api/v1/does-not-exist", IDENTITY.token().build()), 403, "TENANT_NOT_SELECTED");
        assertProblem(get(port, "/api/v1/does-not-exist", IDENTITY.token()
                .tenant("a", UUID.randomUUID()).tenant("b", UUID.randomUUID()).build()), 403, "TENANT_NOT_SELECTED");
        assertProblem(get(port, "/api/v1/does-not-exist", IDENTITY.token()
                .organizationWithoutTenant("legacy").build()), 403, "TENANT_NOT_SELECTED");
    }

    /**
     * A tenant the service accepts as active. Most services ask the test identity server, which knows
     * every tenant; tenant-service owns the tenant register and creates one.
     */
    protected UUID activeTenant() throws Exception {
        return UUID.randomUUID();
    }

    @Test
    void shouldReachTheApplicationWithAValidTenantToken() throws Exception {
        String token = IDENTITY.token().tenant("demo", activeTenant()).build();
        HttpResponse<String> response = get(port, "/api/v1/does-not-exist", token);
        assertProblem(response, 404, "RESOURCE_NOT_FOUND");
        assertThat(response.headers().firstValue("Content-Security-Policy")).hasValue("default-src 'none'; frame-ancestors 'none'");
        assertThat(response.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
    }

    protected HttpResponse<String> get(int targetPort, String path, String bearerToken) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + targetPort + path)).GET();
        if (bearerToken != null) {
            request.header("Authorization", "Bearer " + bearerToken);
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    protected static void assertProblem(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(JSON.readTree(response.body()).path("code").asString()).isEqualTo(code);
    }

    private static int count(Statement statement, String sql) throws Exception {
        try (ResultSet rs = statement.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
