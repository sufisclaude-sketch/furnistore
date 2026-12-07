package com.furnistore.catalog.brand.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BrandRepository extends JpaRepository<Brand, UUID> {

    Optional<Brand> findByCode(String code);

    List<Brand> findAllByOrderByNameEnAsc();

    List<Brand> findByIdIn(Collection<UUID> ids);
}
