package com.furnistore.catalog.tenancy.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

/** Every query is limited to the current tenant (Hibernate tenant id + Row-Level Security): at most one row. */
public interface CatalogTenantRepository extends JpaRepository<CatalogTenant, UUID> {

    @Query("select t from CatalogTenant t")
    Optional<CatalogTenant> findCurrent();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from CatalogTenant t")
    Optional<CatalogTenant> findCurrentForUpdate();
}
