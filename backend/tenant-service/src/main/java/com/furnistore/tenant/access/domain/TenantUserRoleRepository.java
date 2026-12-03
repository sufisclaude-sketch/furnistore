package com.furnistore.tenant.access.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TenantUserRoleRepository extends JpaRepository<TenantUserRole, UUID> {

    List<TenantUserRole> findByUserId(UUID userId);
}
