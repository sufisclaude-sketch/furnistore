package com.furnistore.catalog.product.api.event;

import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.messaging.IntegrationEvent;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Topic {@code furnistore.catalog.variant.v1} (compacted): everything inventory's and billing's SKU
 * snapshot needs, after any change to the variant, its barcodes or its product (a product change is
 * re-published for each of its variants). {@code sellable} = variant and product both active.
 */
public record VariantChanged(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        Change change,
        UUID variantId,
        UUID productId,
        String sku,
        String productCode,
        String productNameEn,
        @Nullable String productNameAr,
        String optionsLabelEn,
        String optionsLabelAr,
        Map<String, Object> options,
        String trackingMode,
        String uom,
        List<String> barcodes,
        @Nullable String primaryBarcode,
        UUID categoryId,
        @Nullable UUID brandId,
        String taxCategory,
        @Nullable String hsnSacCode,
        String status,
        boolean sellable) implements IntegrationEvent {

    public static final String TOPIC = "furnistore.catalog.variant.v1";

    public enum Change {
        CREATED, UPDATED, DISCONTINUED, REACTIVATED
    }

    @Override
    public UUID aggregateId() {
        return variantId;
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String type() {
        return "com.furnistore.catalog.variant.changed.v1";
    }

    /** A new event id and time; the rest as given. */
    public static VariantChanged now(Change change, UUID tenantId, UUID variantId, UUID productId, String sku,
                                     String productCode, String productNameEn, @Nullable String productNameAr,
                                     String optionsLabelEn, String optionsLabelAr, Map<String, Object> options,
                                     String trackingMode, String uom, List<String> barcodes,
                                     @Nullable String primaryBarcode, UUID categoryId, @Nullable UUID brandId,
                                     String taxCategory, @Nullable String hsnSacCode, String status,
                                     boolean sellable) {
        return new VariantChanged(UuidV7.next(), tenantId, Instant.now(), change, variantId, productId, sku,
                productCode, productNameEn, productNameAr, optionsLabelEn, optionsLabelAr, options, trackingMode, uom,
                barcodes, primaryBarcode, categoryId, brandId, taxCategory, hsnSacCode, status, sellable);
    }
}
