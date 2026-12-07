package com.furnistore.catalog.lookup.api;

import com.furnistore.catalog.media.api.MediaApiMapper;
import com.furnistore.catalog.media.application.ImageService;
import com.furnistore.catalog.media.application.ImageView;
import com.furnistore.catalog.pricing.api.PricingApiMapper;
import com.furnistore.catalog.pricing.application.PriceView;
import com.furnistore.catalog.pricing.application.PricingService;
import com.furnistore.catalog.product.api.ProductApiMapper;
import com.furnistore.catalog.product.application.BarcodeService;
import com.furnistore.catalog.product.application.ProductService;
import com.furnistore.catalog.product.application.VariantService;
import com.furnistore.catalog.product.application.VariantSummary;
import com.furnistore.catalog.product.application.VariantView;
import com.furnistore.commons.web.openapi.ApiAudience;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Read endpoints that combine products, prices and images: the product page, the till search and
 * the barcode scan.
 */
@RestController
@Validated
@RequestMapping("/api/v1")
@Tag(name = "Lookup", description = "Product page, till search and barcode scan")
@ApiAudience(ApiAudience.Audience.ADMIN)
class LookupController {

    private final ProductService products;
    private final VariantService variants;
    private final BarcodeService barcodes;
    private final PricingService pricing;
    private final ImageService images;
    private final ProductApiMapper productMapper;
    private final PricingApiMapper pricingMapper;
    private final MediaApiMapper mediaMapper;

    LookupController(ProductService products, VariantService variants, BarcodeService barcodes, PricingService pricing,
                     ImageService images, ProductApiMapper productMapper, PricingApiMapper pricingMapper,
                     MediaApiMapper mediaMapper) {
        this.products = products;
        this.variants = variants;
        this.barcodes = barcodes;
        this.pricing = pricing;
        this.images = images;
        this.productMapper = productMapper;
        this.pricingMapper = pricingMapper;
        this.mediaMapper = mediaMapper;
    }

    @GetMapping("/products/{productId}")
    @PreAuthorize("@authz.can('product:read')")
    @Transactional(readOnly = true)
    @Operation(summary = "Get a product", description = """
            The product with its variants (barcodes, default price) and images (short-lived signed URLs). \
            Costs only for price managers and finance.""")
    @ApiResponse(responseCode = "200", description = "The product")
    @ApiResponse(responseCode = "404", description = "No such product")
    LookupDtos.ProductDetailResponse product(@PathVariable UUID productId) {
        var product = products.get(productId);
        List<VariantView> own = variants.list(productId);
        Map<UUID, PriceView> prices = pricing.defaultPrices(own.stream().map(VariantView::id).toList());
        return new LookupDtos.ProductDetailResponse(productMapper.toResponse(product),
                own.stream().map(variant -> new LookupDtos.VariantWithPrice(productMapper.toResponse(variant),
                        prices.containsKey(variant.id()) ? pricingMapper.toResponse(prices.get(variant.id())) : null))
                        .toList(),
                mediaMapper.toResponses(images.list(productId)));
    }

    @GetMapping("/variants")
    @PreAuthorize("@authz.can('product:read')")
    @Transactional(readOnly = true)
    @Operation(summary = "Find variants (till search)", description = """
            Exact SKU or barcode first, then SKUs starting with the text and variants of products matching every \
            word. By default only sellable variants (variant and product active). Up to 50.""")
    @ApiResponse(responseCode = "200", description = "Matching variants with default selling price")
    List<LookupDtos.VariantLookupResponse> findVariants(
            @Parameter(example = "oslo grey") @RequestParam @NotBlank @Size(max = 100) String q,
            @RequestParam(defaultValue = "true") boolean sellableOnly,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit) {
        return lookups(variants.lookup(q, sellableOnly, limit));
    }

    @GetMapping("/barcodes/{value}")
    @PreAuthorize("@authz.can('product:read')")
    @Transactional(readOnly = true)
    @Operation(summary = "Scan a barcode", description = "The variant with this barcode, whether sellable or not.")
    @ApiResponse(responseCode = "200", description = "The variant")
    @ApiResponse(responseCode = "404", description = "Unknown barcode")
    LookupDtos.VariantLookupResponse scan(@Parameter(example = "2000000000015") @PathVariable @Size(max = 48) String value) {
        UUID variantId = barcodes.lookup(value).id();
        return lookups(List.copyOf(variants.summaries(Set.of(variantId)).values())).getFirst();
    }

    private List<LookupDtos.VariantLookupResponse> lookups(List<VariantSummary> summaries) {
        Map<UUID, PriceView> prices = pricing.defaultPrices(summaries.stream().map(VariantSummary::variantId).toList());
        Map<UUID, ImageView> pictures = images.primaryImages(summaries.stream().map(VariantSummary::productId)
                .collect(Collectors.toSet()));
        return summaries.stream().map(summary -> {
            PriceView price = prices.get(summary.variantId());
            ImageView picture = pictures.get(summary.productId());
            return new LookupDtos.VariantLookupResponse(summary.variantId(), summary.productId(), summary.sku(),
                    summary.productCode(), summary.productNameEn(), summary.productNameAr(), summary.optionsLabelEn(),
                    summary.optionsLabelAr(), summary.primaryBarcode(), summary.trackingMode(), summary.uom(),
                    summary.sellable(), price == null ? null : price.selling(), price == null ? null : price.mrp(),
                    picture == null ? null : picture.url());
        }).toList();
    }
}
