package com.furnistore.tenant.access.infrastructure;

import com.furnistore.commons.security.IdentityClaims;
import com.furnistore.commons.security.TenantContext;
import com.furnistore.commons.security.access.AccessSnapshot;
import com.furnistore.commons.security.access.AccessSnapshotProvider;
import com.furnistore.commons.security.access.AccessSnapshotUnavailableException;
import com.furnistore.tenant.access.application.AccessService;
import com.furnistore.tenant.tenant.application.TenantService;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/**
 * tenant-service owns the access model, so it reads snapshots from its own database instead of
 * calling itself over HTTP. The lookup runs under the token's tenant, so RLS scopes it. An unknown
 * tenant is reported as status {@code null}, which the security filter refuses like a suspended one.
 */
@Component
class LocalAccessSnapshotProvider implements AccessSnapshotProvider {

    private final AccessService accessService;
    private final TenantService tenantService;

    LocalAccessSnapshotProvider(AccessService accessService, TenantService tenantService) {
        this.accessService = accessService;
        this.tenantService = tenantService;
    }

    @Override
    public AccessSnapshot load(IdentityClaims identity, UUID tenantId, String bearerToken) {
        TenantContext lookup = new TenantContext(tenantId, identity.userId(), identity.username(),
                Set.of(), Set.of(), false, false, null);
        try {
            return TenantContext.callAs(lookup, () -> {
                String status = tenantService.statusOf(tenantId).map(Enum::name).orElse(null);
                if (!AccessSnapshot.ACTIVE.equals(status)) {
                    return new AccessSnapshot(tenantId, identity.userId(), Set.of(), Set.of(), false, status, Set.of());
                }
                AccessService.AccessView view = accessService.accessOf(identity.userId());
                return new AccessSnapshot(tenantId, identity.userId(), view.permissions(), view.branchIds(),
                        view.allBranches(), status, tenantService.enabledFeatures());
            });
        } catch (DataAccessException e) {
            throw new AccessSnapshotUnavailableException("Access model unavailable", e);
        }
    }
}
