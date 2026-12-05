package com.furnistore.tenant.user.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface TenantUserRepository extends JpaRepository<TenantUser, UUID> {

    Optional<TenantUser> findByUserId(UUID userId);

    Page<TenantUser> findByStatus(TenantUserStatus status, Pageable pageable);

    Page<TenantUser> findByUserIdIn(Collection<UUID> userIds, Pageable pageable);

    Page<TenantUser> findByUserIdInAndStatus(Collection<UUID> userIds, TenantUserStatus status, Pageable pageable);

    long countByStatusNot(TenantUserStatus status);
}
