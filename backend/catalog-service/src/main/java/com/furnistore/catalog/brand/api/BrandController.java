package com.furnistore.catalog.brand.api;

import com.furnistore.catalog.brand.application.BrandService;
import com.furnistore.commons.web.openapi.ApiAudience;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/brands")
@Tag(name = "Brands", description = "Brands and manufacturers")
@ApiAudience(ApiAudience.Audience.ADMIN)
class BrandController {

    private final BrandService brands;
    private final BrandApiMapper mapper;

    BrandController(BrandService brands, BrandApiMapper mapper) {
        this.brands = brands;
        this.mapper = mapper;
    }

    @GetMapping
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "List brands", description = "By name.")
    @ApiResponse(responseCode = "200", description = "Brands")
    List<BrandDtos.BrandResponse> list() {
        return mapper.toResponses(brands.list());
    }

    @GetMapping("/{brandId}")
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "Get a brand")
    @ApiResponse(responseCode = "200", description = "The brand")
    @ApiResponse(responseCode = "404", description = "No such brand")
    BrandDtos.BrandResponse get(@PathVariable UUID brandId) {
        return mapper.toResponse(brands.get(brandId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Create a brand")
    @ApiResponse(responseCode = "201", description = "Brand created")
    @ApiResponse(responseCode = "409", description = "Code in use (DUPLICATE_CODE)")
    BrandDtos.BrandResponse create(@Valid @RequestBody BrandDtos.BrandRequest request) {
        return mapper.toResponse(brands.create(request.toCommand()));
    }

    @PutMapping("/{brandId}")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Rename a brand", description = "Send the version you read; the code cannot change.")
    @ApiResponse(responseCode = "200", description = "Brand updated")
    @ApiResponse(responseCode = "409", description = "Changed by someone else (CONCURRENT_MODIFICATION)")
    BrandDtos.BrandResponse update(@PathVariable UUID brandId, @Valid @RequestBody BrandDtos.BrandRequest request) {
        return mapper.toResponse(brands.update(brandId, request.toCommand()));
    }

    @PostMapping("/{brandId}/deactivate")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Deactivate a brand", description = "New products can no longer use it; existing ones keep it.")
    @ApiResponse(responseCode = "200", description = "Brand deactivated")
    BrandDtos.BrandResponse deactivate(@PathVariable UUID brandId) {
        return mapper.toResponse(brands.deactivate(brandId));
    }

    @PostMapping("/{brandId}/reactivate")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Reactivate a brand")
    @ApiResponse(responseCode = "200", description = "Brand active")
    BrandDtos.BrandResponse reactivate(@PathVariable UUID brandId) {
        return mapper.toResponse(brands.reactivate(brandId));
    }
}
