package com.furnistore.catalog.category.domain;

import org.jspecify.annotations.Nullable;

/** One choice of an ENUM attribute: a stable code and its labels. */
public record AllowedValue(String value, String labelEn, @Nullable String labelAr) {
}
