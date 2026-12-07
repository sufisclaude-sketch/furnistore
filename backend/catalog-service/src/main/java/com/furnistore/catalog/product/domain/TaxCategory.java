package com.furnistore.catalog.product.domain;

/** How the tenant's tax engine treats the product (rates come from billing, by country and HSN). */
public enum TaxCategory {
    STANDARD, ZERO_RATED, EXEMPT
}
