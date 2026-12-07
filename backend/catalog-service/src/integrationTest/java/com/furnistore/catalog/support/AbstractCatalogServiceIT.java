package com.furnistore.catalog.support;

import com.furnistore.catalog.CatalogServiceApplication;
import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.messaging.CloudEventHeaders;
import com.furnistore.commons.security.Permissions;
import com.furnistore.commons.test.AbstractServiceSmokeIT;
import com.furnistore.commons.test.FurniStoreKafka;
import com.furnistore.commons.test.FurniStoreMinio;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.jspecify.annotations.Nullable;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Base of every catalog-service integration test: the real application on PostgreSQL (app role,
 * RLS), Kafka and MinIO, with tokens and access snapshots from the test identity server. Tenants are
 * created the way production learns them: a {@code TenantChanged} event on tenant-service's topic,
 * consumed through the inbox. All subclasses share one Spring context.
 */
@ContextConfiguration(classes = CatalogServiceApplication.class)
public abstract class AbstractCatalogServiceIT extends AbstractServiceSmokeIT {

    protected static final JsonMapper JSON = JsonMapper.builder().build();
    protected static final String BUCKET = "furnistore-catalog";
    protected static final String TENANT_TOPIC = "furnistore.tenant.tenant.v1";
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final KafkaProducer<String, String> PRODUCER = new KafkaProducer<>(Map.of(
            ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, FurniStoreKafka.bootstrapServers()),
            new StringSerializer(), new StringSerializer());

    @DynamicPropertySource
    static void catalogInfrastructure(DynamicPropertyRegistry registry) {
        FurniStoreKafka.register(registry);
        FurniStoreKafka.createTopics(TENANT_TOPIC);
        FurniStoreMinio.register(registry, BUCKET);
        registry.add("furnistore.messaging.consumers.initial-interval", () -> "200ms");
        registry.add("furnistore.messaging.consumers.max-interval", () -> "500ms");
    }

    /**
     * A tenant known to the catalog, with three users: a catalog manager (product and price
     * management), a sales clerk (read only) and a finance user (read, finance:read).
     */
    protected record TestTenant(UUID id, String alias, UUID manager, UUID clerk, UUID finance) {

        public String managerToken() {
            return token(manager);
        }

        public String clerkToken() {
            return token(clerk);
        }

        public String financeToken() {
            return token(finance);
        }

        public String token(UUID user) {
            return IDENTITY.token().subject(user).username("user-" + user).tenant(alias, id).build();
        }
    }

    protected TestTenant tenant() throws Exception {
        return tenant("SA", "SAR", null);
    }

    /** Publishes the tenant's {@code TenantChanged} and waits until the catalog has its projection and RETAIL list. */
    protected TestTenant tenant(String country, String currency, @Nullable Integer maxSkus) throws Exception {
        UUID tenantId = UuidV7.next();
        TestTenant tenant = new TestTenant(tenantId, "t-" + tenantId.toString().substring(28), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID());
        IDENTITY.grant(tenantId, tenant.manager(), Set.of(Permissions.PRODUCT_READ, Permissions.PRODUCT_WRITE,
                Permissions.PRICE_MANAGE), Set.of(), true);
        IDENTITY.grant(tenantId, tenant.clerk(), Set.of(Permissions.PRODUCT_READ), Set.of(), true);
        IDENTITY.grant(tenantId, tenant.finance(), Set.of(Permissions.PRODUCT_READ, Permissions.FINANCE_READ), Set.of(), true);
        publishTenantChanged(UuidV7.next(), tenantId, country, currency, maxSkus, Instant.now());
        await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofMillis(250)).until(() -> {
            HttpResponse<String> lists = send("GET", "/api/v1/price-lists", tenant.clerkToken(), null);
            return lists.statusCode() == 200 && lists.body().contains("\"RETAIL\"");
        });
        return tenant;
    }

    /** What tenant-service publishes (TenantChanged), with CloudEvents headers. */
    protected static void publishTenantChanged(UUID eventId, UUID tenantId, String country, String currency,
                                               @Nullable Integer maxSkus, Instant occurredAt) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", eventId.toString());
        body.put("tenantId", tenantId.toString());
        body.put("occurredAt", occurredAt.toString());
        body.put("change", "ACTIVATED");
        body.put("alias", "t-" + tenantId);
        body.put("country", country);
        body.put("currency", currency);
        body.put("status", "ACTIVE");
        body.put("planCode", maxSkus == null ? "ENTERPRISE" : "STARTER");
        body.put("maxSkus", maxSkus);
        var record = new ProducerRecord<>(TENANT_TOPIC, tenantId + ":" + tenantId, JSON.writeValueAsString(body));
        record.headers().add(CloudEventHeaders.ID, eventId.toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add(CloudEventHeaders.TYPE, "com.furnistore.tenant.tenant.changed.v1".getBytes(StandardCharsets.UTF_8));
        record.headers().add(CloudEventHeaders.TENANT_ID, tenantId.toString().getBytes(StandardCharsets.UTF_8));
        PRODUCER.send(record).get();
    }

    // ---- catalog set-up through the API ------------------------------------------------------------

    protected UUID category(TestTenant tenant, String code, @Nullable UUID parentId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("nameEn", "Category " + code);
        body.put("nameAr", "فئة " + code);
        body.put("parentId", parentId);
        return id(json(send("POST", "/api/v1/categories", tenant.managerToken(), body), 201));
    }

    protected UUID enumAttribute(TestTenant tenant, String code, String level, String... values) throws Exception {
        List<Map<String, Object>> allowed = new ArrayList<>();
        for (String value : values) {
            allowed.add(Map.of("value", value, "labelEn", value.charAt(0) + value.substring(1).toLowerCase(),
                    "labelAr", "عربي " + value));
        }
        return id(json(send("POST", "/api/v1/attributes", tenant.managerToken(), Map.of("code", code, "nameEn", code,
                "dataType", "ENUM", "level", level, "allowedValues", allowed)), 201));
    }

    protected void attach(TestTenant tenant, UUID categoryId, UUID attributeId, boolean required) throws Exception {
        List<Map<String, Object>> current = new ArrayList<>();
        for (JsonNode existing : json(send("GET", "/api/v1/categories/" + categoryId + "/attributes",
                tenant.managerToken(), null), 200)) {
            if (existing.path("definedOn").asString().equals(categoryId.toString())) {
                current.add(Map.of("attributeId", existing.path("attribute").path("id").asString(),
                        "required", existing.path("required").asBoolean(),
                        "sortOrder", existing.path("sortOrder").asInt()));
            }
        }
        current.add(Map.of("attributeId", attributeId.toString(), "required", required, "sortOrder", current.size()));
        json(send("PUT", "/api/v1/categories/" + categoryId + "/attributes", tenant.managerToken(), current), 200);
    }

    protected JsonNode product(TestTenant tenant, String code, UUID categoryId, Map<String, Object> attributes)
            throws Exception {
        return product(tenant, code, "Product " + code, categoryId, attributes);
    }

    protected JsonNode product(TestTenant tenant, String code, String nameEn, UUID categoryId,
                               Map<String, Object> attributes) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("nameEn", nameEn);
        body.put("nameAr", "كنبة أوسلو");
        body.put("categoryId", categoryId);
        body.put("taxCategory", "STANDARD");
        body.put("attributes", attributes);
        return json(send("POST", "/api/v1/products", tenant.managerToken(), body), 201);
    }

    protected HttpResponse<String> addVariant(TestTenant tenant, UUID productId, String sku, Map<String, Object> options)
            throws Exception {
        return send("POST", "/api/v1/products/" + productId + "/variants", tenant.managerToken(),
                Map.of("sku", sku, "options", options, "trackingMode", "SERIALIZED", "uom", "EA"));
    }

    protected UUID variant(TestTenant tenant, UUID productId, String sku, Map<String, Object> options) throws Exception {
        return id(json(addVariant(tenant, productId, sku, options), 201));
    }

    /** A simple active product with one variant (no required attributes), for tests about other things. */
    protected record Sellable(UUID categoryId, UUID productId, UUID variantId) {
    }

    protected Sellable sellable(TestTenant tenant, String code) throws Exception {
        UUID categoryId = category(tenant, "CAT-" + code, null);
        UUID productId = id(product(tenant, code, categoryId, Map.of()));
        UUID variantId = variant(tenant, productId, code + "-01", Map.of());
        json(send("POST", "/api/v1/products/" + productId + "/activate", tenant.managerToken(), null), 200);
        return new Sellable(categoryId, productId, variantId);
    }

    // ---- HTTP --------------------------------------------------------------------------------------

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

    /** A multipart upload with one file part named {@code file}. */
    protected HttpResponse<String> upload(String path, String token, String filename, String declaredType, byte[] content)
            throws Exception {
        String boundary = "furnistore-" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename
                + "\"\r\nContent-Type: " + declaredType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(content);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    protected static HttpResponse<byte[]> fetch(String url) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(url)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    protected static JsonNode json(HttpResponse<String> response, int expectedStatus) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(expectedStatus);
        return JSON.readTree(response.body());
    }

    protected static UUID id(JsonNode node) {
        return UUID.fromString(node.path("id").asString());
    }

    @FunctionalInterface
    protected interface IndexedCall<T> {
        T call(int index) throws Exception;
    }

    /** Runs {@code count} calls at the same moment and returns their results in order. */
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
}
