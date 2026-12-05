package com.furnistore.tenant.tenant.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface TenantSettingsRepository extends JpaRepository<TenantSettings, UUID> {

    /** The current tenant's settings (RLS and Hibernate's tenant filter leave at most one row). */
    Optional<TenantSettings> findFirstByOrderByCreatedAtAsc();
}
