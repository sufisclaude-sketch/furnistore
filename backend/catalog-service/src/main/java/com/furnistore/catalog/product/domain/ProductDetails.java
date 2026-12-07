package com.furnistore.catalog.product.domain;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

/** Everything about a product that can change; {@code attributes} already checked against its category. */
public record ProductDetails(String nameEn, @Nullable String nameAr, @Nullable String descriptionEn,
                             @Nullable String descriptionAr, UUID categoryId, @Nullable UUID brandId,
                             TaxCategory taxCategory, @Nullable String hsnSacCode, JsonNode attributes) {
}
