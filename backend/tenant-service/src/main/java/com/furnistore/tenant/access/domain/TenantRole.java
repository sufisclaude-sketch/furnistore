package com.furnistore.tenant.access.domain;

import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** A role inside one tenant: a built-in one (see BuiltInRole) or a custom one created by the tenant admin. */
@Entity
@Table(name = "tenant_role")
public class TenantRole extends TenantScopedEntity {

    @Column(nullable = false, updatable = false)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(name = "built_in", nullable = false, updatable = false)
    private boolean builtIn;

    protected TenantRole() {
    }

    public TenantRole(String code, String name, boolean builtIn) {
        this.code = code;
        this.name = name;
        this.builtIn = builtIn;
    }

    /** Custom roles only; built-in roles keep their names. */
    public void rename(String newName) {
        this.name = newName;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public boolean isBuiltIn() {
        return builtIn;
    }
}
