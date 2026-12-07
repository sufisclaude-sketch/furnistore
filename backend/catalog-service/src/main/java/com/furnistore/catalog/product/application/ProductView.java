package com.furnistore.catalog.product.application;

import com.furnistore.catalog.product.domain.Product;
import com.furnistore.catalog.product.domain.ProductStatus;
import com.furnistore.catalog.product.domain.TaxCategory;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record ProductView(UUID id, String code, String nameEn, @Nullable String nameAr, @Nullable String descriptionEn,
                          @Nullable String descriptionAr, UUID categoryId, @Nullable UUID brandId,
                          TaxCategory taxCategory, @Nullable String hsnSacCode, JsonNode attributes,
                          ProductStatus status, @Nullable Instant updatedAt, long version) {

    static ProductView of(Product product) {
        return new ProductView(product.getId(), product.getCode(), product.getNameEn(), product.getNameAr(),
                product.getDescriptionEn(), product.getDescriptionAr(), product.getCategoryId(), product.getBrandId(),
                product.getTaxCategory(), product.getHsnSacCode(), product.getAttributes(), product.getStatus(),
                product.getUpdatedAt(), product.getVersion());
    }
}
