package com.furnistore.commons.security.access;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.UUID;

/**
 * The caller's permissions and branch scope inside one tenant, as tenant-service computes them from
 * role assignments, plus the tenant's status and enabled feature flags. Read from
 * {@code GET /api/v1/me}; extra fields in that response are ignored.
 *
 * @param tenantStatus {@code ACTIVE}, {@code SUSPENDED}, ...; anything but {@code ACTIVE} (or a
 *                     missing status) blocks the tenant's requests in every service
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AccessSnapshot(
        UUID tenantId,
        UUID userId,
        Set<String> permissions,
        Set<UUID> branchIds,
        boolean allBranches,
        @Nullable String tenantStatus,
        Set<String> features) {

    public static final String ACTIVE = "ACTIVE";

    public AccessSnapshot {
        permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
        branchIds = branchIds == null ? Set.of() : Set.copyOf(branchIds);
        features = features == null ? Set.of() : Set.copyOf(features);
    }

    /** Fail closed: an unknown status counts as inactive. */
    @JsonIgnore
    public boolean tenantActive() {
        return ACTIVE.equals(tenantStatus);
    }
}
