package com.furnistore.catalog.tenancy.domain;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

/** The parts of tenant-service's {@code TenantChanged} the catalog keeps. */
public record TenantState(String country, String currency, String status, String planCode,
                          @Nullable Integer maxSkus, Instant occurredAt) {
}
