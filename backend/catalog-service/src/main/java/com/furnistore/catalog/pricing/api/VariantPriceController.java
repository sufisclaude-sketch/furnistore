package com.furnistore.catalog.pricing.api;

import com.furnistore.catalog.pricing.application.PricingService;
import com.furnistore.commons.web.openapi.ApiAudience;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@Tag(name = "Prices")
@ApiAudience(ApiAudience.Audience.ADMIN)
class VariantPriceController {

    private final PricingService pricing;
    private final PricingApiMapper mapper;

    VariantPriceController(PricingService pricing, PricingApiMapper mapper) {
        this.pricing = pricing;
        this.mapper = mapper;
    }

    @GetMapping("/api/v1/variants/{variantId}/prices")
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "A variant's prices", description = "In every list. Costs only for price managers and finance.")
    @ApiResponse(responseCode = "200", description = "Prices")
    @ApiResponse(responseCode = "404", description = "No such variant")
    List<PricingDtos.PriceResponse> prices(@PathVariable UUID variantId) {
        return mapper.toPriceResponses(pricing.variantPrices(variantId));
    }
}
