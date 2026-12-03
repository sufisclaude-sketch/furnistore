package com.furnistore.tenant.access.domain;

import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/** A user holds a role in the tenant, for one branch or (branchId null) for every branch. */
@Entity
@Table(name = "tenant_user_role")
public class TenantUserRole extends TenantScopedEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "role_id", nullable = false, updatable = false)
    private UUID roleId;

    @Column(name = "branch_id", updatable = false)
    private @Nullable UUID branchId;

    protected TenantUserRole() {
    }

    public TenantUserRole(UUID userId, UUID roleId, @Nullable UUID branchId) {
        this.userId = userId;
        this.roleId = roleId;
        this.branchId = branchId;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getRoleId() {
        return roleId;
    }

    public @Nullable UUID getBranchId() {
        return branchId;
    }
}
