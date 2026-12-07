package com.furnistore.catalog.category.application;

import java.util.UUID;

/**
 * An attribute that applies to a category, set on it or inherited from an ancestor
 * ({@code definedOn}); the nearest category's setting wins.
 */
public record EffectiveAttribute(AttributeView attribute, boolean required, int sortOrder, UUID definedOn) {
}
