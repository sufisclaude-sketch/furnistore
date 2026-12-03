package com.furnistore.tenant.access.infrastructure;

import com.furnistore.commons.security.IdentityClaims;
import com.furnistore.commons.security.TenantContext;
import com.furnistore.commons.security.access.AccessSnapshot;
import com.furnistore.commons.security.access.AccessSnapshotProvider;
import com.furnistore.commons.security.access.AccessSnapshotUnavailableException;
import com.furnistore.tenant.access.application.AccessService;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/**
 * tenant-service owns the access model, so it reads snapshots from its own database instead of
 * calling itself over HTTP. The lookup runs under the token's tenant, so RLS scopes it.
 */
@Component
class LocalAccessSnapshotProvider implements AccessSnapshotProvider {

    private final AccessService accessService;

    LocalAccessSnapshotProvider(AccessService accessService) {
        this.accessService = accessService;
    }

    @Override
    public AccessSnapshot load(IdentityClaims identity, UUID tenantId, String bearerToken) {
        TenantContext lookup = new TenantContext(tenantId, identity.userId(), identity.username(),
                Set.of(), Set.of(), false, false, null);
        try {
            AccessService.AccessView view = TenantContext.callAs(lookup, () -> accessService.accessOf(identity.userId()));
            return new AccessSnapshot(tenantId, identity.userId(), view.permissions(), view.branchIds(), view.allBranches());
        } catch (DataAccessException e) {
            throw new AccessSnapshotUnavailableException("Access model unavailable", e);
        }
    }
}
