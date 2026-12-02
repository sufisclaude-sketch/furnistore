package com.furnistore.gateway;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Routes each /api/v1 resource to the right service and proxies the per-service OpenAPI specs for
 * the aggregated Swagger UI. Downstream services are stubbed with the JDK HTTP server (no Docker).
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "management.server.port=0",
                "management.otlp.metrics.export.enabled=false",
                "management.tracing.sampling.probability=0.0"
        })
@ActiveProfiles("local")
class GatewayRoutingTest {

    private static final List<String> SERVICES = List.of("tenant", "catalog", "inventory", "billing");
    private static final Map<String, HttpServer> STUBS = new LinkedHashMap<>();
    private static final Map<String, List<String>> RECEIVED = new ConcurrentHashMap<>();
    private static final Map<String, String> FORWARDED_HOST = new ConcurrentHashMap<>();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    static {
        for (String service : SERVICES) {
            STUBS.put(service, startStub(service));
        }
    }

    @Value("${local.server.port}")
    int port;

    @Value("${local.management.port}")
    int managementPort;

    @DynamicPropertySource
    static void downstreamServices(DynamicPropertyRegistry registry) {
        STUBS.forEach((name, server) -> registry.add("furnistore.gateway.services." + name,
                () -> "http://localhost:" + server.getAddress().getPort()));
    }

    @AfterAll
    static void stopStubs() {
        STUBS.values().forEach(server -> server.stop(0));
    }

    @Test
    void shouldRouteEachResourceToItsService() throws Exception {
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("/api/v1/branches/7", "tenant");
        expected.put("/api/v1/products/42", "catalog");
        expected.put("/api/v1/goods-receipts", "inventory");
        expected.put("/api/v1/stock-items/FS-000123/timeline", "inventory");
        expected.put("/api/v1/invoices?page=0&size=20", "billing");
        expected.put("/api/v1/dashboard/billing/today", "billing");

        for (var entry : expected.entrySet()) {
            HttpResponse<String> response = get(port, entry.getKey());
            assertThat(response.statusCode()).as(entry.getKey()).isEqualTo(200);
            assertThat(response.body()).as(entry.getKey()).isEqualTo(entry.getValue());
        }
        assertThat(RECEIVED.get("catalog")).contains("/api/v1/products/42");
        assertThat(RECEIVED.get("billing")).contains("/api/v1/invoices?page=0&size=20");
    }

    @Test
    void shouldReturn404ForUnknownResource() throws Exception {
        assertThat(get(port, "/api/v1/unknown-things").statusCode()).isEqualTo(404);
    }

    @Test
    void shouldProxyEachServiceSpecForSwaggerUi() throws Exception {
        for (String service : SERVICES) {
            HttpResponse<String> response = get(port, "/api-docs/" + service);
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isEqualTo(service);
            assertThat(RECEIVED.get(service)).contains(ApiDocsRoutesConfiguration.SERVICE_SPEC_PATH);
            // Services build the spec's "servers" URL from this, so "Try it out" goes through the gateway.
            assertThat(FORWARDED_HOST.get(service)).isEqualTo("localhost:" + port);
        }
    }

    @Test
    void shouldListOneSwaggerEntryPerService() throws Exception {
        HttpResponse<String> response = get(port, "/v3/api-docs/swagger-config");
        assertThat(response.statusCode()).isEqualTo(200);
        List<String> names = new ArrayList<>();
        for (JsonNode url : JSON.readTree(response.body()).path("urls")) {
            names.add(url.path("name").asString());
        }
        assertThat(names).containsExactlyInAnyOrderElementsOf(SERVICES);
        assertThat(get(port, "/swagger-ui.html").statusCode()).isIn(200, 302);
    }

    @Test
    void shouldExposeActuatorOnManagementPortOnly() throws Exception {
        assertThat(get(managementPort, "/actuator/health").statusCode()).isEqualTo(200);
        assertThat(get(port, "/actuator/health").statusCode()).isEqualTo(404);
    }

    private static HttpResponse<String> get(int port, String path) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static HttpServer startStub(String name) {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", exchange -> {
                RECEIVED.computeIfAbsent(name, k -> new CopyOnWriteArrayList<>())
                        .add(exchange.getRequestURI().toString());
                String forwardedHost = exchange.getRequestHeaders().getFirst("X-Forwarded-Host");
                if (forwardedHost != null) {
                    FORWARDED_HOST.put(name, forwardedHost);
                }
                byte[] body = name.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
