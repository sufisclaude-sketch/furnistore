package com.furnistore.catalog.pricing.api;

import com.furnistore.catalog.pricing.application.PricingService;
import com.furnistore.commons.web.api.PageResponse;
import com.furnistore.commons.web.openapi.ApiAudience;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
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

import java.util.List;
import java.util.UUID;

/** Price lists (tenant-wide) and their prices. Costs are shown only to price managers and finance. */
@RestController
@Validated
@RequestMapping("/api/v1/price-lists")
@Tag(name = "Prices", description = "Price lists and prices")
@ApiAudience(ApiAudience.Audience.ADMIN)
class PriceListController {

    private final PricingService pricing;
    private final PricingApiMapper mapper;

    PriceListController(PricingService pricing, PricingApiMapper mapper) {
        this.pricing = pricing;
        this.mapper = mapper;
    }

    @GetMapping
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "List price lists", description = "RETAIL is created with the company and is the default at first.")
    @ApiResponse(responseCode = "200", description = "Price lists by code")
    List<PricingDtos.PriceListResponse> lists() {
        return mapper.toListResponses(pricing.lists());
    }

    @GetMapping("/{priceListId}")
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "Get a price list")
    @ApiResponse(responseCode = "200", description = "The price list")
    @ApiResponse(responseCode = "404", description = "No such price list")
    PricingDtos.PriceListResponse get(@PathVariable UUID priceListId) {
        return mapper.toResponse(pricing.list(priceListId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.can('price:manage')")
    @Operation(summary = "Create a price list", description = "In the company's currency. If default, it replaces the current default.")
    @ApiResponse(responseCode = "201", description = "Price list created")
    @ApiResponse(responseCode = "409", description = "Code in use (DUPLICATE_CODE)")
    PricingDtos.PriceListResponse create(@Valid @RequestBody PricingDtos.PriceListRequest request) {
        return mapper.toResponse(pricing.create(request.toCommand()));
    }

    @PutMapping("/{priceListId}")
    @PreAuthorize("@authz.can('price:manage')")
    @Operation(summary = "Update a price list", description = "Rename it or make it the default; send the version you read.")
    @ApiResponse(responseCode = "200", description = "Price list updated")
    @ApiResponse(responseCode = "422", description = "Unsetting the default (make another list the default instead)")
    PricingDtos.PriceListResponse update(@PathVariable UUID priceListId,
                                         @Valid @RequestBody PricingDtos.PriceListRequest request) {
        return mapper.toResponse(pricing.update(priceListId, request.toCommand()));
    }

    @PostMapping("/{priceListId}/deactivate")
    @PreAuthorize("@authz.can('price:manage')")
    @Operation(summary = "Deactivate a price list", description = "Not the default list.")
    @ApiResponse(responseCode = "200", description = "Price list deactivated")
    @ApiResponse(responseCode = "422", description = "It is the default list")
    PricingDtos.PriceListResponse deactivate(@PathVariable UUID priceListId) {
        return mapper.toResponse(pricing.deactivate(priceListId));
    }

    @PostMapping("/{priceListId}/reactivate")
    @PreAuthorize("@authz.can('price:manage')")
    @Operation(summary = "Reactivate a price list")
    @ApiResponse(responseCode = "200", description = "Price list active")
    PricingDtos.PriceListResponse reactivate(@PathVariable UUID priceListId) {
        return mapper.toResponse(pricing.reactivate(priceListId));
    }

    @GetMapping("/{priceListId}/prices")
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "Prices of a list", description = "Optionally for one variant. Costs only for price managers and finance.")
    @ApiResponse(responseCode = "200", description = "One page of prices")
    PageResponse<PricingDtos.PriceResponse> prices(
            @PathVariable UUID priceListId,
            @RequestParam(required = false) @Nullable UUID variantId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return PageResponse.of(pricing.prices(priceListId, variantId, PageRequest.of(page, size, Sort.by("variantId"))),
                mapper::toResponse);
    }

    @PutMapping("/{priceListId}/prices")
    @PreAuthorize("@authz.can('price:manage')")
    @Operation(summary = "Set prices", description = """
            Creates or replaces the prices of up to 200 variants, all or none. Rules: amounts not negative and in \
            the list's currency; minimum price ≤ selling ≤ MRP. Each changed price is published (without cost).""")
    @ApiResponse(responseCode = "200", description = "The prices as stored")
    @ApiResponse(responseCode = "422", description = "Rule broken (BUSINESS_RULE_VIOLATION), wrong currency "
            + "(CURRENCY_MISMATCH), unknown variant, or the list is inactive")
    List<PricingDtos.PriceResponse> setPrices(@PathVariable UUID priceListId,
                                              @Valid @RequestBody PricingDtos.PriceBatchRequest request) {
        return mapper.toPriceResponses(pricing.upsert(priceListId,
                request.prices().stream().map(PricingDtos.PriceRequest::toCommand).toList()));
    }
}
