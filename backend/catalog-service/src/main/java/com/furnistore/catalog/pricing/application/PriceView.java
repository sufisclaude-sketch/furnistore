package com.furnistore.catalog.pricing.application;

import com.furnistore.catalog.pricing.domain.Price;
import com.furnistore.catalog.pricing.domain.PriceAmounts;
import com.furnistore.commons.core.money.Money;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/** A price; {@code cost} is {@code null} unless the caller may see costs ({@code price:manage} or {@code finance:read}). */
public record PriceView(UUID id, UUID priceListId, UUID variantId, Money selling, @Nullable Money mrp,
                        @Nullable Money minPrice, @Nullable Money cost, @Nullable Instant updatedAt, long version) {

    static PriceView of(Price price, boolean withCost) {
        PriceAmounts amounts = price.getAmounts();
        return new PriceView(price.getId(), price.getPriceListId(), price.getVariantId(), amounts.selling(), amounts.mrp(),
                amounts.minPrice(), withCost ? amounts.cost() : null, price.getUpdatedAt(), price.getVersion());
    }
}
