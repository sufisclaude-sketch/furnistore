package com.furnistore.catalog.product.api;

import com.furnistore.catalog.product.application.BarcodeService;
import com.furnistore.catalog.product.application.ProductService;
import com.furnistore.catalog.product.application.VariantService;
import com.furnistore.catalog.product.domain.BarcodeType;
import com.furnistore.catalog.product.domain.ProductStatus;
import com.furnistore.catalog.product.domain.TaxCategory;
import com.furnistore.catalog.product.domain.TrackingMode;
import com.furnistore.catalog.product.domain.Uom;
import com.furnistore.catalog.product.domain.VariantStatus;
import com.furnistore.catalog.shared.api.ApiJson;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Request and response bodies of the product, variant and barcode endpoints (also used by the lookup endpoints). */
public final class ProductDtos {

    private ProductDtos() {
    }

    @Schema(name = "ProductRequest", description = "A product; new products start as DRAFT")
    public record ProductRequest(
            @Schema(description = "Style number, unique in the tenant, fixed once created", example = "OSLO-3S")
            @NotBlank @Pattern(regexp = "^[A-Z0-9][A-Z0-9._-]{0,39}$") String code,
            @Schema(example = "Oslo 3-seater sofa") @NotBlank @Size(max = 200) String nameEn,
            @Schema(example = "كنبة أوسلو ثلاثية", nullable = true) @Nullable @Size(max = 200) String nameAr,
            @Schema(example = "Solid wood frame, high-density foam seats, removable covers.", nullable = true)
            @Nullable @Size(max = 4000) String descriptionEn,
            @Schema(example = "هيكل من الخشب الصلب ومقاعد من الإسفنج عالي الكثافة.", nullable = true)
            @Nullable @Size(max = 4000) String descriptionAr,
            @Schema(description = "An active category", example = "0193a0c0-0000-7000-8000-00000000ca02")
            @NotNull UUID categoryId,
            @Schema(description = "An active brand", example = "0193a0c0-0000-7000-8000-00000000b401", nullable = true)
            @Nullable UUID brandId,
            @Schema(example = "STANDARD") @NotNull TaxCategory taxCategory,
            @Schema(description = "HSN (goods) or SAC (services) code; required in India before activation",
                    example = "94016100", nullable = true) @Nullable @Pattern(regexp = "^[0-9]{4,8}$") String hsnSacCode,
            @Schema(description = "Product-level attributes of the category, by attribute code",
                    example = "{\"material\": \"TEAK\", \"dimensions\": {\"length\": 220, \"width\": 90, \"height\": 85}}")
            @Nullable @Size(max = 50) Map<String, Object> attributes,
            @Schema(description = "On update: the version you read", example = "0", nullable = true)
            @Nullable @PositiveOrZero Long version) {

        ProductService.ProductCommand toCommand() {
            return new ProductService.ProductCommand(code, nameEn, nameAr, descriptionEn, descriptionAr, categoryId,
                    brandId, taxCategory, hsnSacCode, ApiJson.toNodes(attributes), version);
        }
    }

    @Schema(name = "Product")
    public record ProductResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-00000000f001") UUID id,
            @Schema(example = "OSLO-3S") String code,
            @Schema(example = "Oslo 3-seater sofa") String nameEn,
            @Schema(example = "كنبة أوسلو ثلاثية", nullable = true) @Nullable String nameAr,
            @Schema(nullable = true) @Nullable String descriptionEn,
            @Schema(nullable = true) @Nullable String descriptionAr,
            @Schema(example = "0193a0c0-0000-7000-8000-00000000ca02") UUID categoryId,
            @Schema(example = "0193a0c0-0000-7000-8000-00000000b401", nullable = true) @Nullable UUID brandId,
            @Schema(example = "STANDARD") TaxCategory taxCategory,
            @Schema(example = "94016100", nullable = true) @Nullable String hsnSacCode,
            @Schema(example = "{\"material\": \"TEAK\"}") Map<String, Object> attributes,
            @Schema(example = "DRAFT") ProductStatus status,
            @Schema(example = "2026-12-05T09:30:00Z", nullable = true) @Nullable Instant updatedAt,
            @Schema(example = "0") long version) {
    }

    @Schema(name = "ProductSummary", description = "A search hit")
    public record ProductSummaryResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-00000000f001") UUID id,
            @Schema(example = "OSLO-3S") String code,
            @Schema(example = "Oslo 3-seater sofa") String nameEn,
            @Schema(example = "كنبة أوسلو ثلاثية", nullable = true) @Nullable String nameAr,
            @Schema(example = "0193a0c0-0000-7000-8000-00000000ca02") UUID categoryId,
            @Schema(example = "Sofas") String categoryNameEn,
            @Schema(example = "كنب", nullable = true) @Nullable String categoryNameAr,
            @Schema(nullable = true) @Nullable UUID brandId,
            @Schema(example = "Nordhome", nullable = true) @Nullable String brandNameEn,
            @Schema(example = "نوردهوم", nullable = true) @Nullable String brandNameAr,
            @Schema(example = "ACTIVE") ProductStatus status,
            @Schema(description = "Variants on sale", example = "4") int activeVariants,
            @Schema(nullable = true) @Nullable Instant updatedAt,
            @Schema(example = "3") long version) {
    }

    @Schema(name = "VariantRequest", description = "A variant (SKU) of a product")
    public record VariantRequest(
            @Schema(description = "Unique in the tenant, upper case, fixed once created", example = "OSLO-3S-VEL-GRY")
            @NotBlank @Size(max = 40) String sku,
            @Schema(description = "Variant options of the category (VARIANT-level attributes), by attribute code",
                    example = "{\"fabric\": \"VELVET\", \"colour\": \"GREY\"}")
            @Nullable @Size(max = 20) Map<String, Object> options,
            @Schema(description = "SERIALIZED: every unit has a serial number (furniture). QUANTITY: counted (cushions). "
                    + "Fixed once stock has moved.", example = "SERIALIZED") @NotNull TrackingMode trackingMode,
            @Schema(example = "EA") @NotNull Uom uom,
            @Schema(description = "On update: the version you read", example = "0", nullable = true)
            @Nullable @PositiveOrZero Long version) {

        VariantService.VariantCommand toCommand() {
            return new VariantService.VariantCommand(sku, ApiJson.toNodes(options), trackingMode, uom, version);
        }
    }

    @Schema(name = "Barcode")
    public record BarcodeResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-00000000bc01") UUID id,
            @Schema(example = "2000000000015") String value,
            @Schema(example = "INTERNAL") BarcodeType type,
            @Schema(description = "Printed on labels", example = "true") boolean primary) {
    }

    @Schema(name = "Variant")
    public record VariantResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-00000000e001") UUID id,
            @Schema(example = "0193a0c0-0000-7000-8000-00000000f001") UUID productId,
            @Schema(example = "OSLO-3S-VEL-GRY") String sku,
            @Schema(example = "{\"colour\": \"GREY\", \"fabric\": \"VELVET\"}") Map<String, Object> options,
            @Schema(example = "Grey, Velvet") String optionsLabelEn,
            @Schema(example = "رمادي، مخمل") String optionsLabelAr,
            @Schema(example = "SERIALIZED") TrackingMode trackingMode,
            @Schema(example = "EA") Uom uom,
            @Schema(example = "ACTIVE") VariantStatus status,
            @Schema(description = "Stock has moved: the tracking mode can no longer change", example = "false")
            boolean trackingModeLocked,
            List<BarcodeResponse> barcodes,
            @Schema(example = "0") long version) {
    }

    @Schema(name = "BarcodeRequest", description = """
            A barcode for the variant. Give the value of a manufacturer's EAN-13, UPC-A or Code 128, or send only \
            {"type": "INTERNAL"} to have an in-store EAN-13 generated for printing.""")
    public record BarcodeRequest(
            @Schema(example = "6281234567895", nullable = true) @Nullable @Size(max = 48) String value,
            @Schema(example = "EAN13") @NotNull BarcodeType type) {

        BarcodeService.BarcodeCommand toCommand() {
            return new BarcodeService.BarcodeCommand(value, type);
        }
    }
}
