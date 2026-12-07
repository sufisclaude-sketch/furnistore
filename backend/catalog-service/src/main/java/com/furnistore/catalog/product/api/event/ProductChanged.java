package com.furnistore.catalog.product.api.event;

import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.messaging.IntegrationEvent;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Topic {@code furnistore.catalog.product.v1} (compacted): a product's state after a change. What
 * inventory and billing need per SKU is in {@link VariantChanged}; this one is for product-level views.
 */
public record ProductChanged(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        Change change,
        UUID productId,
        String code,
        String nameEn,
        @Nullable String nameAr,
        UUID categoryId,
        @Nullable UUID brandId,
        String taxCategory,
        @Nullable String hsnSacCode,
        Map<String, Object> attributes,
        String status) implements IntegrationEvent {

    public static final String TOPIC = "furnistore.catalog.product.v1";

    public enum Change {
        CREATED, UPDATED, ACTIVATED, DISCONTINUED, REACTIVATED
    }

    public static ProductChanged now(Change change, UUID tenantId, UUID productId, String code, String nameEn,
                                     @Nullable String nameAr, UUID categoryId, @Nullable UUID brandId,
                                     String taxCategory, @Nullable String hsnSacCode, Map<String, Object> attributes,
                                     String status) {
        return new ProductChanged(UuidV7.next(), tenantId, Instant.now(), change, productId, code, nameEn, nameAr,
                categoryId, brandId, taxCategory, hsnSacCode, attributes, status);
    }

    @Override
    public UUID aggregateId() {
        return productId;
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String type() {
        return "com.furnistore.catalog.product.changed.v1";
    }
}
