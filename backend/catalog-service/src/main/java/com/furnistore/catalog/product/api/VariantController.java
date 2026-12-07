package com.furnistore.catalog.product.api;

import com.furnistore.catalog.product.application.BarcodeService;
import com.furnistore.catalog.product.application.VariantService;
import com.furnistore.commons.web.openapi.ApiAudience;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** One variant (SKU) and its barcodes. Searching variants for a till is GET /variants?q= (lookup). */
@RestController
@RequestMapping("/api/v1/variants")
@Tag(name = "Variants", description = "Variants (SKUs) and their barcodes")
@ApiAudience(ApiAudience.Audience.ADMIN)
class VariantController {

    private final VariantService variants;
    private final BarcodeService barcodes;
    private final ProductApiMapper mapper;

    VariantController(VariantService variants, BarcodeService barcodes, ProductApiMapper mapper) {
        this.variants = variants;
        this.barcodes = barcodes;
        this.mapper = mapper;
    }

    @GetMapping("/{variantId}")
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "Get a variant")
    @ApiResponse(responseCode = "200", description = "The variant with its barcodes")
    @ApiResponse(responseCode = "404", description = "No such variant")
    ProductDtos.VariantResponse get(@PathVariable UUID variantId) {
        return mapper.toResponse(variants.get(variantId));
    }

    @PutMapping("/{variantId}")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Update a variant", description = """
            Options, tracking mode and unit; send the SKU unchanged and the version you read. The tracking mode \
            is fixed once stock has moved.""")
    @ApiResponse(responseCode = "200", description = "Variant updated")
    @ApiResponse(responseCode = "409", description = "Changed by someone else, same options as another variant, or "
            + "tracking mode locked (TRACKING_MODE_LOCKED)")
    ProductDtos.VariantResponse update(@PathVariable UUID variantId, @Valid @RequestBody ProductDtos.VariantRequest request) {
        return mapper.toResponse(variants.update(variantId, request.toCommand()));
    }

    @PostMapping("/{variantId}/discontinue")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Discontinue a variant", description = "Off sale; frees a place under the SKU limit.")
    @ApiResponse(responseCode = "200", description = "Variant discontinued")
    ProductDtos.VariantResponse discontinue(@PathVariable UUID variantId) {
        return mapper.toResponse(variants.discontinue(variantId));
    }

    @PostMapping("/{variantId}/reactivate")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Reactivate a variant", description = "Counts against the SKU limit again.")
    @ApiResponse(responseCode = "200", description = "Variant active")
    @ApiResponse(responseCode = "409", description = "SKU limit reached (PLAN_LIMIT_REACHED) or product discontinued")
    ProductDtos.VariantResponse reactivate(@PathVariable UUID variantId) {
        return mapper.toResponse(variants.reactivate(variantId));
    }

    @PostMapping("/{variantId}/barcodes")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Add a barcode", description = """
            EAN-13 and UPC-A check digits are verified. Send {"type": "INTERNAL"} without a value to generate an \
            in-store EAN-13 (prefix 20). The first barcode becomes the primary one (printed on labels).""")
    @ApiResponse(responseCode = "201", description = "The variant with its barcodes")
    @ApiResponse(responseCode = "400", description = "Invalid barcode (VALIDATION_FAILED)")
    @ApiResponse(responseCode = "409", description = "Barcode in use (DUPLICATE_BARCODE)")
    ProductDtos.VariantResponse addBarcode(@PathVariable UUID variantId,
                                           @Valid @RequestBody ProductDtos.BarcodeRequest request) {
        return mapper.toResponse(barcodes.add(variantId, request.toCommand()));
    }

    @DeleteMapping("/{variantId}/barcodes/{barcodeId}")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Remove a barcode", description = "If it was the primary one, the next becomes primary.")
    @ApiResponse(responseCode = "200", description = "The variant with its remaining barcodes")
    @ApiResponse(responseCode = "404", description = "No such barcode on this variant")
    ProductDtos.VariantResponse removeBarcode(@PathVariable UUID variantId, @PathVariable UUID barcodeId) {
        return mapper.toResponse(barcodes.remove(variantId, barcodeId));
    }
}
