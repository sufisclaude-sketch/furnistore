package com.furnistore.tenant.tenant.application;

import com.furnistore.tenant.shared.application.TenantScopes;
import com.furnistore.tenant.tenant.domain.TenantRepository;
import com.furnistore.tenant.tenant.domain.TenantStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;

/**
 * The tenant register for the SaaS owner. Reads use the platform-level table; every change runs
 * inside the target tenant (RLS, audit and outbox of that tenant). Deliberately not transactional
 * itself: each tenant-scoped step opens its own transaction under the tenant.
 */
@Service
public class PlatformTenantService {

    private final TenantRepository tenants;
    private final TenantService tenantService;
    private final TenantAdministration administration;

    public PlatformTenantService(TenantRepository tenants, TenantService tenantService,
                                 TenantAdministration administration) {
        this.tenants = tenants;
        this.tenantService = tenantService;
        this.administration = administration;
    }

    public record TenantDetails(TenantService.TenantView tenant, TenantService.Usage usage, Set<String> features) {
    }

    @Transactional(readOnly = true)
    public Page<TenantService.TenantView> list(@Nullable TenantStatus status, Pageable pageable) {
        return (status == null ? tenants.findAll(pageable) : tenants.findByStatus(status, pageable))
                .map(tenantService::view);
    }

    public TenantDetails details(UUID tenantId) {
        TenantService.TenantView tenant = tenantService.get(tenantId);
        return TenantScopes.callIn(tenantId, () ->
                new TenantDetails(tenant, tenantService.usage(), tenantService.enabledFeatures()));
    }

    public TenantDetails suspend(UUID tenantId, String reason) {
        tenantService.get(tenantId);
        TenantScopes.runIn(tenantId, () -> administration.suspend(reason));
        return details(tenantId);
    }

    public TenantDetails reactivate(UUID tenantId) {
        tenantService.get(tenantId);
        TenantScopes.runIn(tenantId, administration::reactivate);
        return details(tenantId);
    }

    public TenantDetails changePlan(UUID tenantId, String planCode) {
        tenantService.get(tenantId);
        TenantScopes.runIn(tenantId, () -> administration.changePlan(planCode));
        return details(tenantId);
    }

    public TenantDetails setFeature(UUID tenantId, String flag, boolean enabled) {
        tenantService.get(tenantId);
        TenantScopes.runIn(tenantId, () -> administration.setFeature(flag, enabled));
        return details(tenantId);
    }
}
