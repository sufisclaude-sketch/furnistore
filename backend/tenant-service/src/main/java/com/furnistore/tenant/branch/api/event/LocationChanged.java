package com.furnistore.tenant.branch.api.event;

import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.messaging.IntegrationEvent;

import java.time.Instant;
import java.util.UUID;

/** Topic {@code furnistore.tenant.location.v1}: a storage location's state after a change. */
public record LocationChanged(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        Change change,
        UUID locationId,
        UUID branchId,
        String code,
        String name,
        String type,
        boolean active) implements IntegrationEvent {

    public static final String TOPIC = "furnistore.tenant.location.v1";

    public enum Change {
        CREATED, UPDATED
    }

    public static LocationChanged now(Change change, UUID tenantId, UUID locationId, UUID branchId, String code,
                                      String name, String type, boolean active) {
        return new LocationChanged(UuidV7.next(), tenantId, Instant.now(), change, locationId, branchId, code, name,
                type, active);
    }

    @Override
    public UUID aggregateId() {
        return locationId;
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String type() {
        return "com.furnistore.tenant.location.changed.v1";
    }
}
