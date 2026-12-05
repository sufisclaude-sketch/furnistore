package com.furnistore.commons.security.access;

import org.jspecify.annotations.Nullable;

import java.util.UUID;

/** Drops cached access snapshots when tenant-service reports a change (role, scope, tenant status). */
public interface AccessSnapshotEvictor {

    /**
     * @param tenantId the tenant whose access changed
     * @param userId   the user, or {@code null} for every user of the tenant
     */
    void evict(UUID tenantId, @Nullable UUID userId);
}
