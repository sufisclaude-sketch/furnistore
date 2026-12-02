package com.furnistore.commons.test;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Smoke tests every service inherits: starts the real application against PostgreSQL 18 and checks
 * Flyway, health on the management port only, and the OpenAPI conventions.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "management.server.port=0",
                "springdoc.api-docs.enabled=true"
        })
@Import(PostgresTestcontainersConfiguration.class)
@ActiveProfiles("test")
public abstract class AbstractServiceSmokeIT {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Value("${local.server.port}")
    int port;

    @Value("${local.management.port}")
    int managementPort;

    @Autowired
    DataSource dataSource;

    @Test
    void shouldRunFlywayBaseline() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet rs = statement.executeQuery(
                    "select count(*) from flyway_schema_history where version = '1' and success")) {
                rs.next();
                assertThat(rs.getInt(1)).as("V1 baseline applied").isEqualTo(1);
            }
            try (ResultSet rs = statement.executeQuery(
                    "select count(*) from pg_extension where extname = 'pgcrypto'")) {
                rs.next();
                assertThat(rs.getInt(1)).as("pgcrypto installed").isEqualTo(1);
            }
        }
    }

    @Test
    void shouldReportHealthOnManagementPortOnly() throws Exception {
        HttpResponse<String> management = get(managementPort, "/actuator/health");
        assertThat(management.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(management.body()).path("status").asString()).isEqualTo("UP");

        HttpResponse<String> application = get(port, "/actuator/health");
        assertThat(application.statusCode()).as("actuator must not be reachable on the API port").isEqualTo(404);
    }

    @Test
    void shouldPublishOpenApiWithSharedConventions() throws Exception {
        HttpResponse<String> response = get(port, "/v3/api-docs/all");
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode spec = JSON.readTree(response.body());
        assertThat(spec.path("openapi").asString()).startsWith("3.1");
        assertThat(spec.path("components").path("securitySchemes").has("keycloak")).isTrue();
        assertThat(spec.path("components").path("securitySchemes").has("bearer-jwt")).isTrue();
        assertThat(spec.path("components").path("schemas").has("Problem")).isTrue();
    }

    @Test
    void shouldAnswerUnknownApiPathWithProblemJson() throws Exception {
        HttpResponse<String> response = get(port, "/api/v1/does-not-exist");
        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(JSON.readTree(response.body()).path("code").asString()).isEqualTo("RESOURCE_NOT_FOUND");
    }

    private static HttpResponse<String> get(int port, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
