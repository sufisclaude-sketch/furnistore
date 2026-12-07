package com.furnistore.catalog.product.application;

import com.furnistore.catalog.product.domain.TrackingMode;
import com.furnistore.catalog.product.domain.Uom;
import com.furnistore.catalog.product.domain.VariantStatus;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

/**
 * A variant with its barcodes (primary first) and its options as people read them, e.g.
 * {@code optionsLabelEn} "Grey, Velvet".
 */
public record VariantView(UUID id, UUID productId, String sku, JsonNode options, String optionsLabelEn,
                          String optionsLabelAr, TrackingMode trackingMode, Uom uom, VariantStatus status,
                          boolean trackingModeLocked, List<BarcodeView> barcodes, long version) {
}
