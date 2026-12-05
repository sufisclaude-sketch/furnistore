package com.furnistore.tenant.tenant.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * The tenant register (platform-level, no RLS). Tenant-facing code must only call
 * {@code findById(TenantContext.require().tenantId())}; listing is for platform endpoints.
 */
public interface TenantRepository extends JpaRepository<Tenant, UUID> {

    Optional<Tenant> findByAlias(String alias);

    Page<Tenant> findByStatus(TenantStatus status, Pageable pageable);
}
