package com.furnistore.tenant.tenant.application;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import com.furnistore.commons.security.TenantContext;
import com.furnistore.tenant.plan.application.PlanService;
import com.furnistore.tenant.plan.domain.PlanLimits;
import com.furnistore.tenant.tenant.domain.Country;
import com.furnistore.tenant.tenant.domain.Tenant;
import com.furnistore.tenant.tenant.domain.TenantFeatureFlag;
import com.furnistore.tenant.tenant.domain.TenantFeatureFlagRepository;
import com.furnistore.tenant.tenant.domain.TenantRepository;
import com.furnistore.tenant.tenant.domain.TenantStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** The current tenant as other modules and tenant users see it: profile, plan, limits, features. */
@Service
public class TenantService {

    private final TenantRepository tenants;
    private final TenantFeatureFlagRepository flags;
    private final PlanService plans;
    private final List<UsageCounter> counters;

    public TenantService(TenantRepository tenants, TenantFeatureFlagRepository flags, PlanService plans,
                         List<UsageCounter> counters) {
        this.tenants = tenants;
        this.flags = flags;
        this.plans = plans;
        this.counters = counters;
    }

    public record TenantView(UUID id, String alias, String legalName, Country country, String currency,
                             TenantStatus status, PlanService.PlanView plan, @Nullable String idpOrganizationId,
                             @Nullable String failedStep, @Nullable Instant createdAt, long version) {
    }

    public record Usage(Map<UsageCounter.Resource, Long> counts) {

        public long of(UsageCounter.Resource resource) {
            return counts.getOrDefault(resource, 0L);
        }
    }

    @Transactional(readOnly = true)
    public TenantView current() {
        return view(requireCurrent());
    }

    @Transactional(readOnly = true)
    public TenantView get(UUID tenantId) {
        return tenants.findById(tenantId).map(this::view).orElseThrow(() -> new ResourceNotFoundException("Tenant"));
    }

    @Transactional(readOnly = true)
    public Optional<TenantView> findByAlias(String alias) {
        return tenants.findByAlias(alias).map(this::view);
    }

    /** Status of any tenant, for the access snapshot. Empty if tenant-service does not know it. */
    @Transactional(readOnly = true)
    public Optional<TenantStatus> statusOf(UUID tenantId) {
        return tenants.findById(tenantId).map(Tenant::getStatus);
    }

    /** Enabled feature flags of the current tenant. */
    @Transactional(readOnly = true)
    public Set<String> enabledFeatures() {
        return flags.findByEnabledTrueOrderByFlag().stream().map(TenantFeatureFlag::getFlag)
                .collect(Collectors.toCollection(java.util.TreeSet::new));
    }

    @Transactional(readOnly = true)
    public Usage usage() {
        Map<UsageCounter.Resource, Long> counts = new EnumMap<>(UsageCounter.Resource.class);
        counters.forEach(counter -> counts.put(counter.resource(), counter.count()));
        return new Usage(counts);
    }

    /**
     * Early check, without a lock, that one more {@code resource} fits the plan: fails fast before slow
     * work such as creating an identity-provider account. Not a guarantee; the writing transaction
     * must still call {@link #reserveCapacityForOneMore}.
     */
    @Transactional(readOnly = true)
    public void checkCapacityForOneMore(UsageCounter.Resource resource) {
        requireFits(requireCurrent(), resource);
    }

    /**
     * Fails with 409 PLAN_LIMIT_REACHED if one more {@code resource} would exceed the plan. Locks the
     * tenant row ({@code select ... for update}) until the calling transaction ends, so two requests
     * cannot both see room for the last branch or user; call it in the transaction that inserts.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserveCapacityForOneMore(UsageCounter.Resource resource) {
        requireFits(lockCurrent(), resource);
    }

    /** Locks the current tenant's row until the calling transaction ends (plan changes, additions). */
    @Transactional(propagation = Propagation.MANDATORY)
    Tenant lockCurrent() {
        return tenants.findForUpdateById(TenantContext.require().tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Tenant"));
    }

    private void requireFits(Tenant tenant, UsageCounter.Resource resource) {
        PlanLimits limits = plans.get(tenant.getPlanId()).limits();
        Integer limit = resource == UsageCounter.Resource.BRANCHES ? limits.maxBranches() : limits.maxUsers();
        long used = usage().of(resource);
        if (!PlanLimits.fits(limit, used + 1)) {
            throw new DomainException(CommonErrorCode.PLAN_LIMIT_REACHED, "Your plan allows " + limit + " "
                    + resource.name().toLowerCase(java.util.Locale.ROOT) + "; upgrade the plan to add more");
        }
    }

    /** The Keycloak organization of the current tenant. */
    @Transactional(readOnly = true)
    public String organizationId() {
        String organizationId = requireCurrent().getIdpOrganizationId();
        if (organizationId == null) {
            throw new DomainException(CommonErrorCode.CONFLICT, "The tenant is not linked to the identity provider yet");
        }
        return organizationId;
    }

    @Transactional(readOnly = true)
    public Country country() {
        return requireCurrent().getCountry();
    }

    private Tenant requireCurrent() {
        return tenants.findById(TenantContext.require().tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Tenant"));
    }

    TenantView view(Tenant tenant) {
        return new TenantView(tenant.getId(), tenant.getAlias(), tenant.getLegalName(), tenant.getCountry(),
                tenant.getCurrency(), tenant.getStatus(), plans.get(tenant.getPlanId()), tenant.getIdpOrganizationId(),
                tenant.getFailedStep(), tenant.getCreatedAt(), tenant.getVersion());
    }
}
