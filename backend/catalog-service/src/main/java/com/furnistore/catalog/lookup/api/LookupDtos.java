package com.furnistore.catalog.lookup.api;

import com.furnistore.catalog.media.api.MediaDtos;
import com.furnistore.catalog.pricing.api.PricingDtos;
import com.furnistore.catalog.product.api.ProductDtos;
import com.furnistore.catalog.product.domain.TrackingMode;
import com.furnistore.catalog.product.domain.Uom;
import com.furnistore.commons.core.money.Money;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.util.List;
import java.util.UUID;

final class LookupDtos {

    private LookupDtos() {
    }

    @Schema(name = "ProductDetail", description = "A product with its variants, their default prices, and its images")
    record ProductDetailResponse(
            ProductDtos.ProductResponse product,
            List<VariantWithPrice> variants,
            List<MediaDtos.ImageResponse> images) {
    }

    @Schema(name = "VariantWithPrice")
    record VariantWithPrice(
            ProductDtos.VariantResponse variant,
            @Schema(description = "Price in the default list; absent if not priced yet", nullable = true)
            PricingDtos.@Nullable PriceResponse defaultPrice) {
    }

    @Schema(name = "VariantLookup", description = "A SKU as a till or scanner shows it")
    record VariantLookupResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-00000000e001") UUID variantId,
            @Schema(example = "0193a0c0-0000-7000-8000-00000000f001") UUID productId,
            @Schema(example = "OSLO-3S-VEL-GRY") String sku,
            @Schema(example = "OSLO-3S") String productCode,
            @Schema(example = "Oslo 3-seater sofa") String productNameEn,
            @Schema(example = "كنبة أوسلو ثلاثية", nullable = true) @Nullable String productNameAr,
            @Schema(example = "Grey, Velvet") String optionsLabelEn,
            @Schema(example = "رمادي، مخمل") String optionsLabelAr,
            @Schema(example = "2000000000015", nullable = true) @Nullable String primaryBarcode,
            @Schema(example = "SERIALIZED") TrackingMode trackingMode,
            @Schema(example = "EA") Uom uom,
            @Schema(description = "Variant and product are active", example = "true") boolean sellable,
            @Schema(description = "Selling price in the default list", nullable = true) @Nullable Money sellingPrice,
            @Schema(nullable = true) @Nullable Money mrp,
            @Schema(description = "Main product image, short-lived signed URL", nullable = true) @Nullable URI imageUrl) {
    }
}
