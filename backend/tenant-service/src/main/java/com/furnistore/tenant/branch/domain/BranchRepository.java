package com.furnistore.tenant.branch.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BranchRepository extends JpaRepository<Branch, UUID> {

    Optional<Branch> findByCode(String code);

    List<Branch> findAllByOrderByCode();

    List<Branch> findByIdInOrderByCode(Collection<UUID> ids);

    long countByActiveTrue();
}
