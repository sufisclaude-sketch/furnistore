package com.furnistore.catalog.product.application;

import com.furnistore.catalog.product.domain.TrackingMode;
import com.furnistore.catalog.product.domain.Uom;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/** A SKU as a till or scanner shows it. {@code sellable}: the variant and its product are both active. */
public record VariantSummary(UUID variantId, UUID productId, String sku, String productCode, String productNameEn,
                             @Nullable String productNameAr, String optionsLabelEn, String optionsLabelAr,
                             @Nullable String primaryBarcode, TrackingMode trackingMode, Uom uom, boolean sellable) {
}
