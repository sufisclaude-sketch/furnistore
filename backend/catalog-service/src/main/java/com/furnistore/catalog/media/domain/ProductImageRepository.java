package com.furnistore.catalog.media.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ProductImageRepository extends JpaRepository<ProductImage, UUID> {

    List<ProductImage> findByProductIdOrderBySortOrderAscCreatedAtAsc(UUID productId);

    List<ProductImage> findByProductIdInAndPrimaryTrue(Collection<UUID> productIds);

    long countByProductId(UUID productId);
}
