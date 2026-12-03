package com.furnistore.gateway;

import com.furnistore.commons.test.TestIdentityServer;
import com.furnistore.commons.test.TestImages;
import com.sun.net.httpserver.HttpServer;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Shared infrastructure for gateway tests: Redis (sessions, rate limits), the in-process identity
 * server, and one stub HTTP server per downstream service that records what it received.
 */
final class GatewayTestSupport {

    static final List<String> SERVICES = List.of("tenant", "catalog", "inventory", "billing");
    static final TestIdentityServer IDENTITY = TestIdentityServer.shared();
    static final Map<String, HttpServer> STUBS = new LinkedHashMap<>();
    static final Map<String, List<Received>> RECEIVED = new ConcurrentHashMap<>();

    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>(TestImages.REDIS).withExposedPorts(6379);

    /** One request as a downstream service saw it. */
    record Received(String method, String uri, String authorization, String cookie, String xsrf, String forwardedHost) {
    }

    static {
        REDIS.start();
        for (String service : SERVICES) {
            STUBS.put(service, startStub(service));
        }
    }

    private GatewayTestSupport() {
    }

    static void register(DynamicPropertyRegistry registry) {
        IDENTITY.register(registry);
        registry.add("spring.security.oauth2.client.provider.keycloak.issuer-uri", IDENTITY::issuer);
        registry.add("spring.security.oauth2.client.registration.keycloak.client-secret", () -> "test-bff-secret");
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.data.redis.password", () -> "");
        STUBS.forEach((name, server) -> registry.add("furnistore.gateway.services." + name,
                () -> "http://localhost:" + server.getAddress().getPort()));
    }

    static List<Received> received(String service) {
        return RECEIVED.getOrDefault(service, List.of());
    }

    static Received last(String service) {
        List<Received> requests = received(service);
        return requests.isEmpty() ? null : requests.getLast();
    }

    private static HttpServer startStub(String name) {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", exchange -> {
                var headers = exchange.getRequestHeaders();
                RECEIVED.computeIfAbsent(name, k -> new CopyOnWriteArrayList<>()).add(new Received(
                        exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                        headers.getFirst("Authorization"), headers.getFirst("Cookie"),
                        headers.getFirst("X-XSRF-TOKEN"), headers.getFirst("X-Forwarded-Host")));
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
