package com.furnistore.tenant.access.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface TenantUserRoleRepository extends JpaRepository<TenantUserRole, UUID> {

    List<TenantUserRole> findByUserId(UUID userId);

    long countByRoleId(UUID roleId);

    /** Users other than {@code excludedUser} holding the role for every branch. */
    @Query("select count(distinct a.userId) from TenantUserRole a where a.roleId = :roleId and a.branchId is null "
            + "and a.userId <> :excludedUser")
    long countOtherTenantWideHolders(@Param("roleId") UUID roleId, @Param("excludedUser") UUID excludedUser);
}
