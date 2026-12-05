package com.furnistore.tenant.tenant.api.event;

import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.messaging.IntegrationEvent;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Topic {@code furnistore.tenant.tenant.v1}: the tenant's state after a change (event-carried state
 * transfer). Consumers keep the latest per tenant, e.g. catalog enforces {@code maxSkus}; every
 * service's access cache evicts the tenant (status changes apply within seconds).
 */
public record TenantChanged(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        Change change,
        String alias,
        String country,
        String currency,
        String status,
        String planCode,
        @Nullable Integer maxBranches,
        @Nullable Integer maxUsers,
        @Nullable Integer maxSkus,
        Set<String> features) implements IntegrationEvent {

    public static final String TOPIC = "furnistore.tenant.tenant.v1";

    public enum Change {
        ONBOARDED, STATUS_CHANGED, PLAN_CHANGED, FEATURES_CHANGED
    }

    public TenantChanged {
        features = Set.copyOf(features);
    }

    public static TenantChanged now(Change change, UUID tenantId, String alias, String country, String currency,
                                    String status, String planCode, @Nullable Integer maxBranches,
                                    @Nullable Integer maxUsers, @Nullable Integer maxSkus, Set<String> features) {
        return new TenantChanged(UuidV7.next(), tenantId, Instant.now(), change, alias, country, currency, status,
                planCode, maxBranches, maxUsers, maxSkus, features);
    }

    @Override
    public UUID aggregateId() {
        return tenantId;
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String type() {
        return "com.furnistore.tenant.tenant.changed.v1";
    }
}
