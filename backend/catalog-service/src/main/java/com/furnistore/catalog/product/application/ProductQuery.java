package com.furnistore.catalog.product.application;

import com.furnistore.catalog.category.application.AttributeFilter;
import com.furnistore.catalog.product.domain.ProductStatus;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Product search: free text over names, code, SKUs, barcodes, brand and category names (prefix
 * match on every word), plus filters. {@code categoryId} includes its subcategories.
 */
public record ProductQuery(@Nullable String q, @Nullable UUID categoryId, @Nullable UUID brandId,
                           @Nullable ProductStatus status, List<AttributeFilter> attributes) {

    public ProductQuery {
        attributes = List.copyOf(attributes);
    }
}
