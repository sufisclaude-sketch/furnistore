package com.furnistore.catalog.category.domain;

/** Where an attribute is set. */
public enum AttributeLevel {
    /** Once per product, e.g. material, dimensions, assembly required. */
    PRODUCT,
    /** A variant option that tells variants apart, e.g. fabric, colour, size, finish. */
    VARIANT
}
