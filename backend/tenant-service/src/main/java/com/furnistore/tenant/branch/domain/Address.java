package com.furnistore.tenant.branch.domain;

import org.jspecify.annotations.Nullable;

/** Postal address of a branch. {@code stateCode}: GST state code in India (e.g. 29 = Karnataka). */
public record Address(@Nullable String line1, @Nullable String line2, @Nullable String city,
                      @Nullable String stateCode, @Nullable String postalCode) {

    public static final Address EMPTY = new Address(null, null, null, null, null);
}
