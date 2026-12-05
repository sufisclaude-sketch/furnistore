package com.furnistore.tenant.branch.api.event;

import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.messaging.IntegrationEvent;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/** Topic {@code furnistore.tenant.branch.v1}: a branch's state after a change (inventory and billing keep a copy). */
public record BranchChanged(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        Change change,
        UUID branchId,
        String code,
        String name,
        @Nullable String nameAr,
        String type,
        String timezone,
        @Nullable String stateCode,
        boolean active) implements IntegrationEvent {

    public static final String TOPIC = "furnistore.tenant.branch.v1";

    public enum Change {
        CREATED, UPDATED, DEACTIVATED, REACTIVATED
    }

    public static BranchChanged now(Change change, UUID tenantId, UUID branchId, String code, String name,
                                    @Nullable String nameAr, String type, String timezone, @Nullable String stateCode,
                                    boolean active) {
        return new BranchChanged(UuidV7.next(), tenantId, Instant.now(), change, branchId, code, name, nameAr, type,
                timezone, stateCode, active);
    }

    @Override
    public UUID aggregateId() {
        return branchId;
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String type() {
        return "com.furnistore.tenant.branch.changed.v1";
    }
}
