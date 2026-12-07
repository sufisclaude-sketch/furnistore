package com.furnistore.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.furnistore.gateway.GatewayTestSupport.IDENTITY;
import static com.furnistore.gateway.GatewayTestSupport.SERVICES;
import static com.furnistore.gateway.GatewayTestSupport.last;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The gateway over real HTTP: bearer pass-through and routing, 401 problems instead of login
 * redirects for API calls, the PKCE login redirect and session cookie flags, rate limits, security
 * headers and the aggregated Swagger UI. Downstream services are stubs.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "management.server.port=0",
                "management.otlp.metrics.export.enabled=false",
                "management.tracing.sampling.probability=0.0",
                "furnistore.gateway.rate-limit.per-user.capacity=5",
                "furnistore.gateway.rate-limit.per-tenant-capacity=8"
        })
@ActiveProfiles("local")
class GatewaySecurityIT {

    static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    static final JsonMapper JSON = JsonMapper.builder().build();

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        GatewayTestSupport.register(registry);
    }

    @Value("${local.server.port}")
    int port;

    @Value("${local.management.port}")
    int managementPort;

    @Test
    void shouldRouteBearerRequestsAndPassTheTokenThrough() throws Exception {
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("/api/v1/me", "tenant");
        expected.put("/api/v1/branches/7", "tenant");
        expected.put("/api/v1/tenant", "tenant");
        expected.put("/api/v1/platform/tenants?page=0", "tenant");
        expected.put("/api/v1/roles", "tenant");
        expected.put("/api/v1/permissions", "tenant");
        expected.put("/api/v1/products/42", "catalog");
        expected.put("/api/v1/stock-items/FS-000123/timeline", "inventory");
        expected.put("/api/v1/invoices?page=0&size=20", "billing");

        for (var entry : expected.entrySet()) {
            String token = IDENTITY.token().tenant("demo", UUID.randomUUID()).build();
            HttpResponse<String> response = get(port, entry.getKey(), token);
            assertThat(response.statusCode()).as(entry.getKey()).isEqualTo(200);
            assertThat(response.body()).isEqualTo(entry.getValue());
            assertThat(last(entry.getValue()).uri()).isEqualTo(entry.getKey());
            assertThat(last(entry.getValue()).authorization()).isEqualTo("Bearer " + token);
        }
    }

    @Test
    void shouldRejectInvalidBearerTokensWithoutCallingServices() throws Exception {
        int before = GatewayTestSupport.received("catalog").size();
        String forged = IDENTITY.token().tenant("demo", UUID.randomUUID()).signedWithUnknownKey().build();

        HttpResponse<String> response = get(port, "/api/v1/products/1", forged);

        assertProblem(response, 401, "UNAUTHENTICATED");
        assertThat(GatewayTestSupport.received("catalog")).hasSize(before);
    }

    @Test
    void shouldAnswerApiCallsWithoutSessionWith401InsteadOfRedirect() throws Exception {
        HttpResponse<String> response = get(port, "/api/v1/products/1", null);
        assertProblem(response, 401, "UNAUTHENTICATED");
        assertThat(response.headers().firstValue("Location")).isEmpty();
    }

    @Test
    void shouldStartLoginWithPkceAndSetAStrictSessionCookie() throws Exception {
        HttpResponse<String> response = get(port, "/oauth2/authorization/keycloak", null);

        assertThat(response.statusCode()).isEqualTo(302);
        URI location = URI.create(response.headers().firstValue("Location").orElseThrow());
        assertThat(location.toString()).startsWith(IDENTITY.issuer() + "/protocol/openid-connect/auth");
        Map<String, String> query = query(location);
        assertThat(query).containsEntry("client_id", "furnistore-bff")
                .containsEntry("response_type", "code")
                .containsEntry("code_challenge_method", "S256")
                .containsKey("code_challenge")
                .containsKey("state")
                .containsKey("nonce");
        assertThat(query.get("scope").split(" ")).contains("openid", "organization");

        String cookie = response.headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("__Host-FS_SESSION=")).findFirst().orElseThrow();
        assertThat(cookie).contains("HttpOnly").contains("Secure").contains("SameSite=Strict").contains("Path=/")
                .doesNotContain("Domain=");
    }

    @Test
    void shouldLimitRequestsPerUser() throws Exception {
        UUID user = UUID.randomUUID();
        String token = IDENTITY.token().subject(user).tenant("demo", UUID.randomUUID()).build();
        List<Integer> statuses = new ArrayList<>();
        HttpResponse<String> last = null;
        for (int i = 0; i < 6; i++) {
            last = get(port, "/api/v1/products/" + i, token);
            statuses.add(last.statusCode());
        }
        assertThat(statuses).containsExactly(200, 200, 200, 200, 200, 429);
        assertProblem(last, 429, "RATE_LIMITED");
        assertThat(last.headers().firstValue("Retry-After")).hasValueSatisfying(
                seconds -> assertThat(Integer.parseInt(seconds)).isPositive());
    }

    @Test
    void shouldLimitRequestsPerTenantAcrossUsers() throws Exception {
        UUID tenant = UUID.randomUUID();
        List<Integer> statuses = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            String token = IDENTITY.token().subject(UUID.randomUUID()).tenant("demo", tenant).build();
            statuses.add(get(port, "/api/v1/products/" + i, token).statusCode());
        }
        assertThat(statuses.subList(0, 8)).containsOnly(200);
        assertThat(statuses.get(8)).isEqualTo(429);
    }

    @Test
    void shouldAddSecurityHeadersToApiResponses() throws Exception {
        HttpResponse<String> response = get(port, "/api/v1/products/9",
                IDENTITY.token().tenant("demo", UUID.randomUUID()).build());

        assertThat(response.headers().firstValue("Content-Security-Policy")).hasValue("default-src 'none'; frame-ancestors 'none'");
        assertThat(response.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
        assertThat(response.headers().firstValue("X-Frame-Options")).hasValue("DENY");
        assertThat(response.headers().firstValue("Referrer-Policy")).hasValue("no-referrer");
    }

    @Test
    void shouldProxyEachServiceSpecForTheAggregatedSwaggerUi() throws Exception {
        for (String service : SERVICES) {
            HttpResponse<String> response = get(port, "/api-docs/" + service, null);
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(last(service).uri()).isEqualTo(ApiDocsRoutesConfiguration.SERVICE_SPEC_PATH);
            assertThat(last(service).forwardedHost()).isEqualTo("localhost:" + port);
        }
        JsonNode config = JSON.readTree(get(port, "/v3/api-docs/swagger-config", null).body());
        List<String> names = new ArrayList<>();
        config.path("urls").forEach(url -> names.add(url.path("name").asString()));
        assertThat(names).containsExactlyInAnyOrderElementsOf(SERVICES);
    }

    @Test
    void shouldLoadTheGatewaySignInBarIntoSwaggerUi() throws Exception {
        HttpResponse<String> script = get(port, SwaggerUiSignInConfiguration.SCRIPT, null);
        assertThat(script.statusCode()).isEqualTo(200);
        assertThat(script.headers().firstValue("Content-Type"))
                .hasValueSatisfying(type -> assertThat(type).startsWith("text/javascript"));
        assertThat(script.body()).contains("/swagger-ui/sign-in", "/logout", "_csrf");

        HttpResponse<String> initializer = get(port, "/swagger-ui/swagger-initializer.js", null);
        assertThat(initializer.statusCode()).isEqualTo(200);
        assertThat(initializer.body()).as("springdoc's configuration is kept")
                .contains("furnistore-swagger", "/v3/api-docs/swagger-config")
                .endsWith(SwaggerUiSignInConfiguration.LOADER);
    }

    @Test
    void shouldExposeActuatorOnManagementPortOnlyAndDenyUnknownPaths() throws Exception {
        assertThat(get(managementPort, "/actuator/health", null).statusCode()).isEqualTo(200);
        assertThat(get(port, "/actuator/health", null).statusCode()).isEqualTo(404);
        assertThat(get(port, "/api/v1/unknown-things", IDENTITY.token().tenant("d", UUID.randomUUID()).build())
                .statusCode()).isEqualTo(404);
    }

    private static HttpResponse<String> get(int targetPort, String path, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + targetPort + path)).GET();
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void assertProblem(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(JSON.readTree(response.body()).path("code").asString()).isEqualTo(code);
    }

    private static Map<String, String> query(URI uri) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String pair : uri.getRawQuery().split("&")) {
            String[] parts = pair.split("=", 2);
            result.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                    parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "");
        }
        return result;
    }
}
