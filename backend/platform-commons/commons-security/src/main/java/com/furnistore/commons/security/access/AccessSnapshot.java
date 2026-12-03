package com.furnistore.commons.security.access;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Set;
import java.util.UUID;

/**
 * The caller's permissions and branch scope inside one tenant, as tenant-service computes them from
 * role assignments. Read from {@code GET /api/v1/me}; extra fields in that response are ignored.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AccessSnapshot(
        UUID tenantId,
        UUID userId,
        Set<String> permissions,
        Set<UUID> branchIds,
        boolean allBranches) {

    public AccessSnapshot {
        permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
        branchIds = branchIds == null ? Set.of() : Set.copyOf(branchIds);
    }

    public static AccessSnapshot empty(UUID tenantId, UUID userId) {
        return new AccessSnapshot(tenantId, userId, Set.of(), Set.of(), false);
    }
}
