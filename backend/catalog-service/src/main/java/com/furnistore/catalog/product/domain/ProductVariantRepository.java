package com.furnistore.catalog.product.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProductVariantRepository extends JpaRepository<ProductVariant, UUID> {

    List<ProductVariant> findByProductIdOrderBySkuAsc(UUID productId);

    List<ProductVariant> findByProductIdIn(Collection<UUID> productIds);

    List<ProductVariant> findByIdIn(Collection<UUID> ids);

    Optional<ProductVariant> findBySku(String sku);

    Optional<ProductVariant> findByProductIdAndOptionsKey(UUID productId, String optionsKey);

    long countByStatus(VariantStatus status);
}
