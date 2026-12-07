package com.furnistore.catalog.category.domain;

/** How an attribute's value looks. */
public enum AttributeDataType {
    /** Free text, e.g. a care instruction. */
    TEXT,
    /** A number, e.g. weight 45.5 (with the definition's unit). */
    NUMBER,
    /** Yes or no, e.g. assembly required. */
    BOOLEAN,
    /** One of the definition's allowed values, e.g. material TEAK. */
    ENUM,
    /** {@code {"length": 280, "width": 180, "height": 85}} in the definition's unit. */
    DIMENSIONS
}
