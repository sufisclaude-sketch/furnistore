package com.furnistore.tenant.access.domain;

import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.UUID;

/** One permission granted by a role. */
@Entity
@Table(name = "tenant_role_permission")
public class TenantRolePermission extends TenantScopedEntity {

    @Column(name = "role_id", nullable = false, updatable = false)
    private UUID roleId;

    @Column(nullable = false, updatable = false)
    private String permission;

    protected TenantRolePermission() {
    }

    public TenantRolePermission(UUID roleId, String permission) {
        this.roleId = roleId;
        this.permission = permission;
    }

    public UUID getRoleId() {
        return roleId;
    }

    public String getPermission() {
        return permission;
    }
}
