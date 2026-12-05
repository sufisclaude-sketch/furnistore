package com.furnistore.tenant.plan.domain;

import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.data.PlatformEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

/** A subscription plan with its limits (null = unlimited). Platform-level: no tenant_id. */
@Entity
@Table(name = "plan")
public class Plan extends PlatformEntity {

    @Column(nullable = false, updatable = false)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(name = "max_branches")
    private @Nullable Integer maxBranches;

    @Column(name = "max_users")
    private @Nullable Integer maxUsers;

    @Column(name = "max_skus")
    private @Nullable Integer maxSkus;

    @Column(nullable = false)
    private boolean active;

    protected Plan() {
    }

    public Plan(String code, String name, PlanLimits limits) {
        super(UuidV7.next());
        this.code = code;
        this.active = true;
        apply(name, limits, true);
    }

    public void update(String newName, PlanLimits limits, boolean nowActive) {
        apply(newName, limits, nowActive);
    }

    private void apply(String newName, PlanLimits limits, boolean nowActive) {
        this.name = newName;
        this.maxBranches = limits.maxBranches();
        this.maxUsers = limits.maxUsers();
        this.maxSkus = limits.maxSkus();
        this.active = nowActive;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public boolean isActive() {
        return active;
    }

    public PlanLimits limits() {
        return new PlanLimits(maxBranches, maxUsers, maxSkus);
    }
}
