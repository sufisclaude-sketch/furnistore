package com.furnistore.tenant.access.api.event;

import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.messaging.IntegrationEvent;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/**
 * Topic {@code furnistore.tenant.access.v1}: someone's permissions or branch scope changed. Carries no
 * permissions itself; services evict their cached access snapshot ({@code userId} null = every user of
 * the tenant, e.g. a role's permissions changed) and reload it from {@code GET /api/v1/me}.
 */
public record AccessChanged(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        @Nullable UUID userId,
        Reason reason) implements IntegrationEvent {

    public static final String TOPIC = "furnistore.tenant.access.v1";

    public enum Reason {
        ROLES_ASSIGNED, ROLE_CHANGED, USER_DEACTIVATED, USER_REACTIVATED
    }

    public static AccessChanged of(UUID tenantId, @Nullable UUID userId, Reason reason) {
        return new AccessChanged(UuidV7.next(), tenantId, Instant.now(), userId, reason);
    }

    @Override
    public UUID aggregateId() {
        return userId != null ? userId : tenantId;
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String type() {
        return "com.furnistore.tenant.access.changed.v1";
    }
}
