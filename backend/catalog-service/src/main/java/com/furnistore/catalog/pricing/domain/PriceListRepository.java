package com.furnistore.catalog.pricing.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PriceListRepository extends JpaRepository<PriceList, UUID> {

    Optional<PriceList> findByCode(String code);

    Optional<PriceList> findByDefaultListTrue();

    List<PriceList> findAllByOrderByCodeAsc();
}
