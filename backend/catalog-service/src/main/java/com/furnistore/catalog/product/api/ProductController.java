package com.furnistore.catalog.product.api;

import com.furnistore.catalog.category.application.AttributeFilter;
import com.furnistore.catalog.category.application.AttributeService;
import com.furnistore.catalog.product.application.ProductQuery;
import com.furnistore.catalog.product.application.ProductService;
import com.furnistore.catalog.product.application.VariantService;
import com.furnistore.catalog.product.domain.ProductStatus;
import com.furnistore.catalog.shared.api.PageRequests;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.web.api.PageResponse;
import com.furnistore.commons.web.openapi.ApiAudience;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.MultiValueMap;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Products and their variants. The product detail with prices and images is GET /products/{id} (lookup). */
@RestController
@Validated
@RequestMapping("/api/v1/products")
@Tag(name = "Products", description = "Products (style numbers) and their variants (SKUs)")
@ApiAudience(ApiAudience.Audience.ADMIN)
class ProductController {

    static final String ATTRIBUTE_PREFIX = "attr.";
    static final int MAX_ATTRIBUTE_FILTERS = 10;

    private final ProductService products;
    private final VariantService variants;
    private final AttributeService attributes;
    private final ProductApiMapper mapper;

    ProductController(ProductService products, VariantService variants, AttributeService attributes,
                      ProductApiMapper mapper) {
        this.products = products;
        this.variants = variants;
        this.attributes = attributes;
        this.mapper = mapper;
    }

    @GetMapping
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "Search products", description = """
            Free text matches the start of every word in names, code, SKUs, barcodes, brand, category and attribute \
            labels (`q=oslo gr` finds "Oslo 3-seater sofa" with a grey variant); an exact SKU, barcode or code comes \
            first. Filters: category (with its subcategories), brand, status, and attributes as `attr.<code>=<value>` \
            (e.g. `attr.material=TEAK`, `attr.fabric=VELVET` for a variant option; up to 10). \
            Sort: `nameEn`, `code`, `status`, `createdAt`, `updatedAt`, e.g. `sort=updatedAt,desc`. \
            Arabic words match as written (no stemming).""")
    @ApiResponse(responseCode = "200", description = "One page of products")
    @ApiResponse(responseCode = "422", description = "Unknown attribute in a filter (INVALID_ATTRIBUTE)")
    PageResponse<ProductDtos.ProductSummaryResponse> search(
            @Parameter(example = "oslo velvet") @RequestParam(required = false) @Nullable @Size(max = 100) String q,
            @Parameter(example = "0193a0c0-0000-7000-8000-00000000ca02") @RequestParam(required = false) @Nullable UUID categoryId,
            @RequestParam(required = false) @Nullable UUID brandId,
            @Parameter(example = "ACTIVE") @RequestParam(required = false) @Nullable ProductStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size,
            @Parameter(example = "nameEn,asc") @RequestParam(required = false) @Nullable List<String> sort,
            @Parameter(hidden = true) @RequestParam MultiValueMap<String, String> all) {
        ProductQuery query = new ProductQuery(q, categoryId, brandId, status, attributeFilters(all));
        return PageResponse.of(products.search(query, PageRequests.of(page, size, sort)), mapper::toResponse);
    }

    private List<AttributeFilter> attributeFilters(MultiValueMap<String, String> parameters) {
        List<AttributeFilter> filters = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : parameters.entrySet()) {
            if (!entry.getKey().startsWith(ATTRIBUTE_PREFIX)) {
                continue;
            }
            String code = entry.getKey().substring(ATTRIBUTE_PREFIX.length());
            for (String value : entry.getValue()) {
                filters.add(attributes.filter(code, value));
            }
        }
        if (filters.size() > MAX_ATTRIBUTE_FILTERS) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED,
                    "At most " + MAX_ATTRIBUTE_FILTERS + " attribute filters");
        }
        return filters;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Create a product", description = """
            Starts as DRAFT. Attributes are checked against the category's (PRODUCT level). Next: add variants, \
            prices and images, then activate.""")
    @ApiResponse(responseCode = "201", description = "Product created")
    @ApiResponse(responseCode = "409", description = "Code in use (DUPLICATE_CODE)")
    @ApiResponse(responseCode = "422", description = "Inactive category or brand, or invalid attribute (INVALID_ATTRIBUTE)")
    @ApiResponse(responseCode = "503", description = "The company's catalog is still being set up (TENANT_NOT_READY); retry")
    ProductDtos.ProductResponse create(@Valid @RequestBody ProductDtos.ProductRequest request) {
        return mapper.toResponse(products.create(request.toCommand()));
    }

    @PutMapping("/{productId}")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Update a product", description = """
            Send the version you read; the code cannot change. Moving to another category re-checks attributes \
            and every variant's options; an active product must stay complete. Not on a discontinued product.""")
    @ApiResponse(responseCode = "200", description = "Product updated")
    @ApiResponse(responseCode = "409", description = "Changed by someone else (CONCURRENT_MODIFICATION), or discontinued")
    @ApiResponse(responseCode = "422", description = "Invalid attribute, or the active product would be incomplete")
    ProductDtos.ProductResponse update(@PathVariable UUID productId, @Valid @RequestBody ProductDtos.ProductRequest request) {
        return mapper.toResponse(products.update(productId, request.toCommand()));
    }

    @PostMapping("/{productId}/activate")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Activate a product", description = """
            Puts a DRAFT product on sale. Needs at least one active variant, every required attribute of its \
            category and, in India, an HSN/SAC code.""")
    @ApiResponse(responseCode = "200", description = "Product active")
    @ApiResponse(responseCode = "409", description = "Not a draft (INVALID_PRODUCT_STATE)")
    @ApiResponse(responseCode = "422", description = "Incomplete; the detail lists what is missing")
    ProductDtos.ProductResponse activate(@PathVariable UUID productId) {
        return mapper.toResponse(products.activate(productId));
    }

    @PostMapping("/{productId}/discontinue")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Discontinue a product", description = "Takes it and all its variants off sale; they stop "
            + "counting against the plan's SKU limit. History and stock stay.")
    @ApiResponse(responseCode = "200", description = "Product discontinued")
    ProductDtos.ProductResponse discontinue(@PathVariable UUID productId) {
        return mapper.toResponse(products.discontinue(productId));
    }

    @PostMapping("/{productId}/reactivate")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Reactivate a product", description = "Back to DRAFT; reactivate the variants wanted, then activate.")
    @ApiResponse(responseCode = "200", description = "Product is a draft again")
    ProductDtos.ProductResponse reactivate(@PathVariable UUID productId) {
        return mapper.toResponse(products.reactivate(productId));
    }

    @GetMapping("/{productId}/variants")
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "Variants of a product", description = "By SKU, with barcodes.")
    @ApiResponse(responseCode = "200", description = "Variants")
    List<ProductDtos.VariantResponse> variants(@PathVariable UUID productId) {
        return mapper.toVariantResponses(variants.list(productId));
    }

    @PostMapping("/{productId}/variants")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Add a variant", description = """
            A new SKU of a draft or active product. Options are the category's VARIANT-level attributes; each \
            combination once per product. Counts against the plan's SKU limit.""")
    @ApiResponse(responseCode = "201", description = "Variant created")
    @ApiResponse(responseCode = "409", description = "SKU in use (DUPLICATE_SKU), same options (DUPLICATE_VARIANT), "
            + "SKU limit (PLAN_LIMIT_REACHED) or product discontinued (INVALID_PRODUCT_STATE)")
    @ApiResponse(responseCode = "422", description = "Invalid or missing option (INVALID_ATTRIBUTE)")
    ProductDtos.VariantResponse addVariant(@PathVariable UUID productId,
                                           @Valid @RequestBody ProductDtos.VariantRequest request) {
        return mapper.toResponse(variants.create(productId, request.toCommand()));
    }
}
