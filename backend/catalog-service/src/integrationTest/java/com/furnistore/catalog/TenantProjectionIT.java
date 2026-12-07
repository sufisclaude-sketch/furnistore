package com.furnistore.catalog;

import com.furnistore.catalog.support.AbstractCatalogServiceIT;
import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.security.Permissions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** The tenant projection fed by TenantChanged through the inbox. */
class TenantProjectionIT extends AbstractCatalogServiceIT {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate transactions;

    @Test
    void shouldCreateProjectionAndRetailListInTheTenantsCurrency() throws Exception {
        TestTenant india = tenant("IN", "INR", 500);

        JsonNode lists = json(send("GET", "/api/v1/price-lists", india.clerkToken(), null), 200);
        assertThat(lists).singleElement().satisfies(list -> {
            assertThat(list.path("code").asString()).isEqualTo("RETAIL");
            assertThat(list.path("currency").asString()).isEqualTo("INR");
            assertThat(list.path("defaultList").asBoolean()).isTrue();
        });
        assertThat(projection(india.id())).containsEntry("country", "IN").containsEntry("max_skus", 500);
    }

    @Test
    void shouldApplyEachEventOnce_andIgnoreOlderStates() throws Exception {
        TestTenant tenant = tenant("SA", "SAR", 100);
        UUID eventId = UuidV7.next();
        Instant later = Instant.now().plusSeconds(5);
        publishTenantChanged(eventId, tenant.id(), "SA", "SAR", 200, later);
        await().atMost(Duration.ofSeconds(30)).until(() -> Integer.valueOf(200).equals(projection(tenant.id()).get("max_skus")));

        // Redelivery of the same event (same ce_id) with other content: skipped by the inbox.
        publishTenantChanged(eventId, tenant.id(), "SA", "SAR", 300, later.plusSeconds(5));
        // An older state: ignored by the projection.
        publishTenantChanged(UuidV7.next(), tenant.id(), "SA", "SAR", 50, later.minusSeconds(60));
        // A marker processed after both (same key, same partition).
        publishTenantChanged(UuidV7.next(), tenant.id(), "SA", "SAR", 200, later.plusSeconds(1));
        await().atMost(Duration.ofSeconds(30)).until(() -> processed(tenant.id()) == 4);

        assertThat(projection(tenant.id()).get("max_skus")).isEqualTo(200);
        assertThat(processed(tenant.id())).isEqualTo(4);
    }

    @Test
    void shouldAnswer503WithRetryAfter_whenTenantIsNotKnownYet() throws Exception {
        UUID tenantId = UuidV7.next();
        UUID user = UUID.randomUUID();
        IDENTITY.grant(tenantId, user, Set.of(Permissions.PRODUCT_READ, Permissions.PRODUCT_WRITE), Set.of(), true);
        String token = IDENTITY.token().subject(user).tenant("new-co", tenantId).build();

        HttpResponse<String> response = send("POST", "/api/v1/categories", token,
                Map.of("code", "SOFAS", "nameEn", "Sofas"));
        // Categories do not need the projection; products do.
        assertThat(response.statusCode()).isEqualTo(201);
        response = send("POST", "/api/v1/products", token, Map.of("code", "OSLO", "nameEn", "Oslo sofa",
                "categoryId", id(JSON.readTree(response.body())).toString(), "taxCategory", "STANDARD"));

        assertProblem(response, 503, "TENANT_NOT_READY");
        assertThat(response.headers().firstValue("Retry-After")).hasValue("5");
    }

    private Map<String, Object> projection(UUID tenantId) {
        return inTenant(tenantId, () -> jdbc.queryForMap("select country, currency, max_skus from catalog_tenant"));
    }

    private long processed(UUID tenantId) {
        return inTenant(tenantId, () -> jdbc.queryForObject(
                "select count(*) from processed_event where consumer = 'catalog-service.tenant-projection'", Long.class));
    }

    /** Reads with Row-Level Security set to the tenant, as the application does. */
    private <T> T inTenant(UUID tenantId, java.util.function.Supplier<T> query) {
        return transactions.execute(status -> {
            jdbc.queryForObject("select set_config('app.tenant_id', ?, true)", String.class, tenantId.toString());
            return query.get();
        });
    }
}
