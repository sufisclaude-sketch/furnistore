package com.furnistore.tenant.tenant.domain;

import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** A feature switched on or off for one tenant by the platform administrator. */
@Entity
@Table(name = "tenant_feature_flag")
public class TenantFeatureFlag extends TenantScopedEntity {

    @Column(nullable = false, updatable = false)
    private String flag;

    @Column(nullable = false)
    private boolean enabled;

    protected TenantFeatureFlag() {
    }

    public TenantFeatureFlag(String flag, boolean enabled) {
        this.flag = flag;
        this.enabled = enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getFlag() {
        return flag;
    }

    public boolean isEnabled() {
        return enabled;
    }
}
