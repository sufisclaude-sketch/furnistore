package com.furnistore.catalog.category.application;

import com.furnistore.catalog.category.domain.AttributeLevel;
import tools.jackson.databind.JsonNode;

/**
 * A search filter on one attribute: products whose attributes (level {@code PRODUCT}) or one of whose
 * variants' options (level {@code VARIANT}) have this value.
 */
public record AttributeFilter(String code, AttributeLevel level, JsonNode value) {
}
