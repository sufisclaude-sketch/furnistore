package com.furnistore.tenant.branch.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LocationRepository extends JpaRepository<Location, UUID> {

    List<Location> findByBranchIdOrderByCode(UUID branchId);

    Optional<Location> findByIdAndBranchId(UUID id, UUID branchId);

    boolean existsByBranchIdAndCode(UUID branchId, String code);
}
