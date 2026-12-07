package com.furnistore.catalog.tenancy.application;

import org.jspecify.annotations.Nullable;

import java.util.Currency;

/**
 * What the catalog knows about the current tenant.
 *
 * @param country  ISO country code, e.g. {@code SA}, {@code IN}
 * @param currency the currency of every price
 * @param maxSkus  plan limit of active variants; {@code null} = unlimited
 */
public record TenantProfile(String country, Currency currency, @Nullable Integer maxSkus) {

    /** India: GST needs an HSN/SAC code on every product that is sold. */
    public boolean requiresHsnCode() {
        return "IN".equals(country);
    }
}
