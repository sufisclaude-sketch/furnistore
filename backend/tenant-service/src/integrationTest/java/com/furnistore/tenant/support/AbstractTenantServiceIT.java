package com.furnistore.tenant.support;

import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.security.TenantContext;
import com.furnistore.commons.test.AbstractServiceSmokeIT;
import com.furnistore.commons.test.FurniStoreKafka;
import com.furnistore.tenant.TenantServiceApplication;
import com.furnistore.tenant.tenant.application.TenantAdministration;
import com.furnistore.tenant.tenant.domain.Country;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Base of every tenant-service integration test: the real application on PostgreSQL (app role, RLS)
 * and Kafka, the test identity server for tokens and {@link FakeIdentityProvider} instead of Keycloak.
 * All subclasses share one Spring context. Also runs the shared smoke and security baseline.
 */
@ContextConfiguration(classes = TenantServiceApplication.class)
public abstract class AbstractTenantServiceIT extends AbstractServiceSmokeIT {

    protected static final JsonMapper JSON = JsonMapper.builder().build();
    protected static final UUID PLATFORM_ADMIN = UUID.randomUUID();
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void kafka(DynamicPropertyRegistry registry) {
        FurniStoreKafka.register(registry);
    }

    @Autowired
    protected FakeIdentityProvider identity;

    @Autowired
    protected TenantAdministration administration;

    /** A tenant onboarded through the API, with its administrator and first branch. */
    protected record TestTenant(UUID id, String alias, UUID adminId, UUID branchId) {

        public String adminToken() {
            return token(adminId, true);
        }

        public String token(UUID userId, boolean mfa) {
            var builder = IDENTITY.token().subject(userId).username("user-" + userId).tenant(alias, id);
            return mfa ? builder.mfa().build() : builder.build();
        }
    }

    protected static String platformToken() {
        return IDENTITY.token().subject(PLATFORM_ADMIN).username("platform.admin").realmRole("PLATFORM_SUPER_ADMIN").mfa().build();
    }

    protected static String uniqueAlias() {
        return "t-" + HexFormat.of().toHexDigits(ThreadLocalRandom.current().nextInt());
    }

    protected TestTenant onboard(String plan) throws Exception {
        return onboard(Country.SA, plan);
    }

    protected TestTenant onboard(Country country, String plan) throws Exception {
        String alias = uniqueAlias();
        HttpResponse<String> response = send("POST", "/api/v1/platform/tenants", platformToken(),
                onboardingRequest(alias, country, plan, alias + "@example.com"));
        JsonNode body = json(response, 201);
        UUID tenantId = UUID.fromString(body.path("tenant").path("id").asString());
        UUID adminId = UUID.fromString(body.path("adminUserId").asString());
        TestTenant tenant = new TestTenant(tenantId, alias, adminId, null);
        JsonNode branches = json(send("GET", "/api/v1/branches", tenant.adminToken(), null), 200);
        return new TestTenant(tenantId, alias, adminId, UUID.fromString(branches.get(0).path("id").asString()));
    }

    protected static Map<String, Object> onboardingRequest(String alias, Country country, String plan, String adminEmail) {
        Map<String, Object> branch = new LinkedHashMap<>();
        branch.put("code", "MAIN-01");
        branch.put("name", country == Country.IN ? "Bengaluru Showroom" : "Riyadh Showroom");
        branch.put("type", "STORE");
        branch.put("city", country == Country.IN ? "Bengaluru" : "Riyadh");
        branch.put("stateCode", country == Country.IN ? "29" : null);
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("alias", alias);
        request.put("legalName", "Test Furniture " + alias);
        request.put("country", country.name());
        request.put("planCode", plan);
        request.put("firstBranch", branch);
        request.put("admin", Map.of("email", adminEmail, "firstName", "Faisal", "lastName", "Al-Qahtani"));
        return request;
    }

    /** A user of the tenant with exactly these role assignments (code, branch or null), invited through the API. */
    protected UUID member(TestTenant tenant, String roleCode, @Nullable UUID branchId) throws Exception {
        String email = "member-" + UuidV7.next() + "@example.com";
        Map<String, Object> role = new LinkedHashMap<>();
        role.put("roleCode", roleCode);
        role.put("branchId", branchId);
        JsonNode user = json(send("POST", "/api/v1/users", tenant.adminToken(), Map.of(
                "email", email, "firstName", "Layla", "lastName", "Al-Harbi", "roles", List.of(role))), 201);
        return UUID.fromString(user.path("userId").asString());
    }

    /** Tenant row only (no identity provider, no admin), activated. For the smoke baseline. */
    @Override
    protected UUID activeTenant() {
        UUID tenantId = UuidV7.next();
        TenantContext seed = new TenantContext(tenantId, UUID.randomUUID(), "seed", Set.of(), Set.of(), true, true, null);
        TenantContext.runAs(seed, () -> {
            administration.provision(uniqueAlias(), "Smoke Test Furniture", Country.SA, "STARTER");
            administration.activate();
        });
        return tenantId;
    }

    protected HttpResponse<String> send(String method, String path, @Nullable String token, @Nullable Object body)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    protected static JsonNode json(HttpResponse<String> response, int expectedStatus) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(expectedStatus);
        return JSON.readTree(response.body());
    }

    @FunctionalInterface
    protected interface IndexedCall<T> {
        T call(int index) throws Exception;
    }

    /** Runs {@code count} calls at the same moment (released together) and returns their results in order. */
    protected static <T> List<T> concurrently(int count, IndexedCall<T> call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call(index);
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    protected static List<String> texts(JsonNode array, @Nullable String field) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(field == null ? node.asString() : node.path(field).asString()));
        return values;
    }
}
