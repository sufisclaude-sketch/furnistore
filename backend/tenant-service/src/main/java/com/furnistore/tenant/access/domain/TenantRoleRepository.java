package com.furnistore.tenant.access.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface TenantRoleRepository extends JpaRepository<TenantRole, UUID> {

    Optional<TenantRole> findByCode(String code);
}
