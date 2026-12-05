package com.furnistore.tenant.tenant.domain;

import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.data.PlatformEntity;
import com.furnistore.tenant.shared.domain.TenantServiceErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * One store company. Its id is the {@code tenant_id} on every row of every service and the
 * {@code tenant_id} attribute of its Keycloak organization. Platform-level row (no RLS).
 */
@Entity
@Table(name = "tenant")
public class Tenant extends PlatformEntity {

    @Column(nullable = false, updatable = false)
    private String alias;

    @Column(name = "legal_name", nullable = false)
    private String legalName;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 2)
    private Country country;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "plan_id", nullable = false)
    private UUID planId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TenantStatus status;

    @Column(name = "failed_step")
    private @Nullable String failedStep;

    @Column(name = "idp_organization_id")
    private @Nullable String idpOrganizationId;

    protected Tenant() {
    }

    private Tenant(UUID id, String alias, String legalName, Country country, UUID planId) {
        super(id);
        this.alias = alias;
        this.legalName = legalName;
        this.country = country;
        this.currency = country.currency().getCurrencyCode();
        this.planId = planId;
        this.status = TenantStatus.PROVISIONING;
    }

    /** A new tenant, not usable until onboarding activates it. */
    public static Tenant provision(UUID id, String alias, String legalName, Country country, UUID planId) {
        return new Tenant(id, alias, legalName, country, planId);
    }

    public void linkOrganization(String organizationId) {
        this.idpOrganizationId = Objects.requireNonNull(organizationId);
    }

    public void fail(String step) {
        require(Set.of(TenantStatus.PROVISIONING, TenantStatus.FAILED), "fail onboarding");
        this.status = TenantStatus.FAILED;
        this.failedStep = step;
    }

    /** Onboarding is repeated after a failure. */
    public void resumeProvisioning() {
        require(Set.of(TenantStatus.PROVISIONING, TenantStatus.FAILED), "resume onboarding");
        this.status = TenantStatus.PROVISIONING;
    }

    public void activate() {
        require(Set.of(TenantStatus.PROVISIONING), "activate");
        this.status = TenantStatus.ACTIVE;
        this.failedStep = null;
    }

    public void suspend() {
        require(Set.of(TenantStatus.ACTIVE), "suspend");
        this.status = TenantStatus.SUSPENDED;
    }

    public void reactivate() {
        require(Set.of(TenantStatus.SUSPENDED), "reactivate");
        this.status = TenantStatus.ACTIVE;
    }

    public void changePlan(UUID newPlanId) {
        require(Set.of(TenantStatus.ACTIVE, TenantStatus.SUSPENDED), "change the plan of");
        this.planId = Objects.requireNonNull(newPlanId);
    }

    private void require(Set<TenantStatus> allowed, String action) {
        if (!allowed.contains(status)) {
            throw new DomainException(TenantServiceErrorCode.INVALID_TENANT_STATE,
                    "Cannot " + action + " a tenant that is " + status);
        }
    }

    public String getAlias() {
        return alias;
    }

    public String getLegalName() {
        return legalName;
    }

    public Country getCountry() {
        return country;
    }

    public String getCurrency() {
        return currency;
    }

    public UUID getPlanId() {
        return planId;
    }

    public TenantStatus getStatus() {
        return status;
    }

    public @Nullable String getFailedStep() {
        return failedStep;
    }

    public @Nullable String getIdpOrganizationId() {
        return idpOrganizationId;
    }
}
