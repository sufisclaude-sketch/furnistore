package com.furnistore.tenant.tenant.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * The tenant register (platform-level, no RLS). Tenant-facing code must only call
 * {@code findById(TenantContext.require().tenantId())}; listing is for platform endpoints.
 */
public interface TenantRepository extends JpaRepository<Tenant, UUID> {

    Optional<Tenant> findByAlias(String alias);

    Page<Tenant> findByStatus(TenantStatus status, Pageable pageable);

    /** The tenant row, locked until the transaction ends (plan-limit checks). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Tenant t where t.id = :id")
    Optional<Tenant> findForUpdateById(@Param("id") UUID id);
}
