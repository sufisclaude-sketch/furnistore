package com.furnistore.tenant.access.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface TenantRolePermissionRepository extends JpaRepository<TenantRolePermission, UUID> {

    @Query("select distinct p.permission from TenantRolePermission p where p.roleId in :roleIds")
    Set<String> findPermissionsOfRoles(@Param("roleIds") Collection<UUID> roleIds);

    boolean existsByRoleIdAndPermission(UUID roleId, String permission);

    List<TenantRolePermission> findByRoleId(UUID roleId);
}
