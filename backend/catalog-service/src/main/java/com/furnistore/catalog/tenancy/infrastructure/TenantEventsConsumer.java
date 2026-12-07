package com.furnistore.catalog.tenancy.infrastructure;

import com.furnistore.catalog.tenancy.application.CatalogTenants;
import com.furnistore.catalog.tenancy.domain.TenantState;
import com.furnistore.commons.messaging.consumer.ConsumedEvent;
import com.furnistore.commons.messaging.consumer.IntegrationEventConsumer;
import com.furnistore.commons.messaging.consumer.UnreadableEventException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.Set;

/**
 * Keeps the tenant projection from tenant-service's {@code furnistore.tenant.tenant.v1} (compacted:
 * a new instance reads the latest state of every tenant). Runs once per event (inbox).
 */
@Component
class TenantEventsConsumer implements IntegrationEventConsumer {

    static final String TOPIC = "furnistore.tenant.tenant.v1";

    private final CatalogTenants tenants;

    TenantEventsConsumer(CatalogTenants tenants) {
        this.tenants = tenants;
    }

    @Override
    public String name() {
        return "tenant-projection";
    }

    @Override
    public Set<String> topics() {
        return Set.of(TOPIC);
    }

    @Override
    public void handle(ConsumedEvent event) {
        JsonNode body = event.body();
        tenants.apply(new TenantState(
                text(body, "country"),
                text(body, "currency"),
                text(body, "status"),
                text(body, "planCode"),
                body.path("maxSkus").isNumber() ? body.path("maxSkus").asInt() : null,
                occurredAt(body)));
    }

    private static Instant occurredAt(JsonNode body) {
        JsonNode value = body.path("occurredAt");
        if (value.isNumber()) {
            // Epoch seconds with fraction, if a producer writes timestamps as numbers.
            return Instant.ofEpochMilli(value.decimalValue().movePointRight(3).longValue());
        }
        try {
            return Instant.parse(text(body, "occurredAt"));
        } catch (java.time.format.DateTimeParseException e) {
            throw new UnreadableEventException("TenantChanged with an invalid occurredAt");
        }
    }

    private static String text(JsonNode body, String field) {
        String value = body.path(field).asString(null);
        if (value == null || value.isBlank()) {
            throw new UnreadableEventException("TenantChanged without " + field);
        }
        return value;
    }
}
