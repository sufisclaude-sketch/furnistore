package com.furnistore.catalog.pricing.api.event;

import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.core.money.Money;
import com.furnistore.commons.messaging.IntegrationEvent;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/**
 * Topic {@code furnistore.catalog.price.v1} (compacted, one key per price list and variant): the
 * selling price, MRP and minimum price after a change. The cost price is never published.
 */
public record PriceChanged(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        Change change,
        UUID priceId,
        UUID priceListId,
        String priceListCode,
        boolean defaultList,
        UUID variantId,
        Money selling,
        @Nullable Money mrp,
        @Nullable Money minPrice) implements IntegrationEvent {

    public static final String TOPIC = "furnistore.catalog.price.v1";

    public enum Change {
        CREATED, UPDATED
    }

    public static PriceChanged now(Change change, UUID tenantId, UUID priceId, UUID priceListId, String priceListCode,
                                   boolean defaultList, UUID variantId, Money selling, @Nullable Money mrp,
                                   @Nullable Money minPrice) {
        return new PriceChanged(UuidV7.next(), tenantId, Instant.now(), change, priceId, priceListId, priceListCode,
                defaultList, variantId, selling, mrp, minPrice);
    }

    @Override
    public UUID aggregateId() {
        return priceId;
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String type() {
        return "com.furnistore.catalog.price.changed.v1";
    }
}
