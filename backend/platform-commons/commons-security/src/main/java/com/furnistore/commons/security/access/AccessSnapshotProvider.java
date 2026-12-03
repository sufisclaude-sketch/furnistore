package com.furnistore.commons.security.access;

import com.furnistore.commons.security.IdentityClaims;

import java.util.UUID;

/**
 * Loads the caller's {@link AccessSnapshot}. Services use the HTTP implementation (tenant-service,
 * cached); tenant-service provides its own implementation reading its database.
 */
public interface AccessSnapshotProvider {

    /**
     * @param identity    claims of the validated token
     * @param tenantId    the tenant the token selects
     * @param bearerToken the caller's raw access token, relayed so the lookup is tenant-scoped too
     * @throws AccessSnapshotUnavailableException when the source cannot answer (fail closed)
     */
    AccessSnapshot load(IdentityClaims identity, UUID tenantId, String bearerToken);
}
