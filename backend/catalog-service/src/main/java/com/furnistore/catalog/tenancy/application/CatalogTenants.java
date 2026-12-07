package com.furnistore.catalog.tenancy.application;

import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.catalog.tenancy.domain.CatalogTenant;
import com.furnistore.catalog.tenancy.domain.CatalogTenantRepository;
import com.furnistore.catalog.tenancy.domain.TenantState;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.RetryLaterException;
import com.furnistore.commons.security.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.function.LongSupplier;

/**
 * The tenant projection: kept up to date from {@code TenantChanged} and read by every write that
 * needs the tenant's currency, country rules or SKU limit.
 */
@Service
public class CatalogTenants {

    private static final Logger log = LoggerFactory.getLogger(CatalogTenants.class);
    private static final Duration RETRY_AFTER = Duration.ofSeconds(5);

    private final CatalogTenantRepository tenants;
    private final ApplicationEventPublisher events;

    public CatalogTenants(CatalogTenantRepository tenants, ApplicationEventPublisher events) {
        this.tenants = tenants;
        this.events = events;
    }

    /**
     * The current tenant's profile. Right after onboarding it may not have arrived yet: then 503
     * {@code TENANT_NOT_READY} with {@code Retry-After}.
     */
    @Transactional(readOnly = true)
    public TenantProfile current() {
        return profile(tenants.findCurrent().orElseThrow(CatalogTenants::notReady));
    }

    /**
     * Checks, under a lock on the tenant row, that {@code additional} more active variants fit the
     * plan; concurrent requests wait, so they cannot both take the last place. Call inside the
     * transaction that creates or reactivates the variants, with a counter of the active ones.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public TenantProfile reserveSkus(int additional, LongSupplier activeSkus) {
        CatalogTenant tenant = tenants.findCurrentForUpdate().orElseThrow(CatalogTenants::notReady);
        Integer limit = tenant.getMaxSkus();
        if (limit != null && activeSkus.getAsLong() + additional > limit) {
            throw new DomainException(CommonErrorCode.PLAN_LIMIT_REACHED,
                    "The plan allows " + limit + " active SKUs. Discontinue some or upgrade the plan.");
        }
        return profile(tenant);
    }

    /** Applies a {@code TenantChanged} (inside the consumer's transaction, under the tenant's system context). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void apply(TenantState state) {
        var existing = tenants.findCurrentForUpdate();
        if (existing.isPresent()) {
            if (!existing.get().update(state)) {
                log.debug("Ignoring an older tenant state from {}", state.occurredAt());
            }
            return;
        }
        tenants.saveAndFlush(new CatalogTenant(state));
        var created = tenants.findCurrent().orElseThrow();
        events.publishEvent(new CatalogTenantCreated(TenantContext.require().tenantId(), created.getCurrency()));
    }

    private static TenantProfile profile(CatalogTenant tenant) {
        return new TenantProfile(tenant.getCountry(), tenant.getCurrency(), tenant.getMaxSkus());
    }

    private static RetryLaterException notReady() {
        return new RetryLaterException(CatalogErrorCode.TENANT_NOT_READY,
                "The catalog for this company is still being set up. Try again in a few seconds.", RETRY_AFTER);
    }
}
