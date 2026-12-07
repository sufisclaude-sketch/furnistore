package com.furnistore.catalog.tenancy.application;

import java.util.Currency;
import java.util.UUID;

/**
 * In-process event: the catalog has just learned about a tenant. Listeners run synchronously in the
 * same transaction (e.g. pricing creates the default price list).
 */
public record CatalogTenantCreated(UUID tenantId, Currency currency) {
}
