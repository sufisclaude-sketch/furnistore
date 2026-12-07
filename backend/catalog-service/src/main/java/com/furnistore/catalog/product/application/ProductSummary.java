package com.furnistore.catalog.product.application;

import com.furnistore.catalog.product.domain.ProductStatus;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/** A search hit: the product with its category and brand names and how many SKUs are on sale. */
public record ProductSummary(UUID id, String code, String nameEn, @Nullable String nameAr, UUID categoryId,
                             String categoryNameEn, @Nullable String categoryNameAr, @Nullable UUID brandId,
                             @Nullable String brandNameEn, @Nullable String brandNameAr, ProductStatus status,
                             int activeVariants, @Nullable Instant updatedAt, long version) {
}
