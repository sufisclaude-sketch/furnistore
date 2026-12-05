package com.furnistore.tenant.tenant.application;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import com.furnistore.commons.data.audit.AuditTrail;
import com.furnistore.commons.security.TenantContext;
import com.furnistore.tenant.plan.application.PlanService;
import com.furnistore.tenant.plan.domain.PlanLimits;
import com.furnistore.tenant.tenant.api.event.TenantChanged;
import com.furnistore.tenant.tenant.domain.Country;
import com.furnistore.tenant.tenant.domain.Tenant;
import com.furnistore.tenant.tenant.domain.TenantFeatureFlag;
import com.furnistore.tenant.tenant.domain.TenantFeatureFlagRepository;
import com.furnistore.tenant.tenant.domain.TenantRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * State changes of the <em>current</em> tenant: onboarding steps, suspension, plan and features.
 * Platform endpoints call it inside the target tenant ({@code TenantScopes.callIn}), so each change
 * commits together with its audit record and its {@link TenantChanged} event (outbox).
 */
@Service
public class TenantAdministration {

    private final TenantRepository tenants;
    private final TenantFeatureFlagRepository flags;
    private final PlanService plans;
    private final TenantService tenantService;
    private final AuditTrail audit;
    private final ApplicationEventPublisher events;

    public TenantAdministration(TenantRepository tenants, TenantFeatureFlagRepository flags, PlanService plans,
                                TenantService tenantService, AuditTrail audit, ApplicationEventPublisher events) {
        this.tenants = tenants;
        this.flags = flags;
        this.plans = plans;
        this.tenantService = tenantService;
        this.audit = audit;
        this.events = events;
    }

    /** Onboarding step 1: the tenant row, id = the current context's tenant. */
    @Transactional
    public TenantService.TenantView provision(String alias, String legalName, Country country, String planCode) {
        PlanService.PlanView plan = plans.get(planCode);
        if (!plan.active()) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, "Plan " + planCode + " is not offered");
        }
        Tenant tenant = tenants.save(Tenant.provision(currentTenantId(), alias, legalName, country, plan.id()));
        record("tenant.onboarding.started", tenant, Map.of("alias", alias, "country", country.name(), "plan", planCode));
        return tenantService.view(tenant);
    }

    @Transactional
    public void resumeProvisioning() {
        Tenant tenant = current();
        tenant.resumeProvisioning();
        record("tenant.onboarding.resumed", tenant, Map.of());
    }

    @Transactional
    public void linkOrganization(String organizationId) {
        current().linkOrganization(organizationId);
    }

    @Transactional
    public void markFailed(String step) {
        Tenant tenant = current();
        tenant.fail(step);
        record("tenant.onboarding.failed", tenant, Map.of("step", step));
    }

    @Transactional
    public TenantService.TenantView activate() {
        Tenant tenant = current();
        tenant.activate();
        record("tenant.activated", tenant, Map.of());
        return publish(TenantChanged.Change.ONBOARDED, tenant);
    }

    @Transactional
    public TenantService.TenantView suspend(String reason) {
        Tenant tenant = current();
        tenant.suspend();
        record("tenant.suspended", tenant, Map.of("reason", reason));
        return publish(TenantChanged.Change.STATUS_CHANGED, tenant);
    }

    @Transactional
    public TenantService.TenantView reactivate() {
        Tenant tenant = current();
        tenant.reactivate();
        record("tenant.reactivated", tenant, Map.of());
        return publish(TenantChanged.Change.STATUS_CHANGED, tenant);
    }

    /** A downgrade is refused while the tenant uses more branches or users than the new plan allows. */
    @Transactional
    public TenantService.TenantView changePlan(String planCode) {
        Tenant tenant = tenantService.lockCurrent(); // no branch or user can be added while we count
        PlanService.PlanView plan = plans.get(planCode);
        TenantService.Usage usage = tenantService.usage();
        PlanLimits limits = plan.limits();
        if (!PlanLimits.fits(limits.maxBranches(), usage.of(UsageCounter.Resource.BRANCHES))
                || !PlanLimits.fits(limits.maxUsers(), usage.of(UsageCounter.Resource.USERS))) {
            throw new DomainException(CommonErrorCode.PLAN_LIMIT_REACHED,
                    "The tenant uses more branches or users than plan " + planCode + " allows");
        }
        String previous = plans.get(tenant.getPlanId()).code();
        tenant.changePlan(plan.id());
        record("tenant.plan.changed", tenant, Map.of("from", previous, "to", planCode));
        return publish(TenantChanged.Change.PLAN_CHANGED, tenant);
    }

    @Transactional
    public TenantService.TenantView setFeature(String flag, boolean enabled) {
        Tenant tenant = current();
        TenantFeatureFlag feature = flags.findByFlag(flag).orElseGet(() -> new TenantFeatureFlag(flag, enabled));
        feature.setEnabled(enabled);
        flags.save(feature);
        record("tenant.feature.changed", tenant, Map.of("flag", flag, "enabled", enabled));
        return publish(TenantChanged.Change.FEATURES_CHANGED, tenant);
    }

    private TenantService.TenantView publish(TenantChanged.Change change, Tenant tenant) {
        tenants.saveAndFlush(tenant);
        TenantService.TenantView view = tenantService.view(tenant);
        PlanLimits limits = view.plan().limits();
        events.publishEvent(TenantChanged.now(change, tenant.getId(), tenant.getAlias(), tenant.getCountry().name(),
                tenant.getCurrency(), tenant.getStatus().name(), view.plan().code(), limits.maxBranches(),
                limits.maxUsers(), limits.maxSkus(), tenantService.enabledFeatures()));
        return view;
    }

    private void record(String action, Tenant tenant, Map<String, Object> details) {
        Map<String, Object> facts = new LinkedHashMap<>(details);
        facts.put("status", tenant.getStatus().name());
        audit.record(action, "Tenant", tenant.getId().toString(), facts);
    }

    private Tenant current() {
        return tenants.findById(currentTenantId()).orElseThrow(() -> new ResourceNotFoundException("Tenant"));
    }

    private static java.util.UUID currentTenantId() {
        return TenantContext.require().tenantId();
    }
}
