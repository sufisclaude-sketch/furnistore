package com.furnistore.catalog.pricing.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PriceRepository extends JpaRepository<Price, UUID> {

    Page<Price> findByPriceListId(UUID priceListId, Pageable pageable);

    List<Price> findByPriceListIdAndVariantIdIn(UUID priceListId, Collection<UUID> variantIds);

    List<Price> findByVariantId(UUID variantId);
}
