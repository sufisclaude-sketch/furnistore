package com.furnistore.catalog.product.domain;

/** Only ACTIVE variants count against the plan's SKU limit. */
public enum VariantStatus {
    ACTIVE, DISCONTINUED
}
