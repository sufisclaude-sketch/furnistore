package com.furnistore.catalog.category.api;

import com.furnistore.catalog.category.application.AttributeService;
import com.furnistore.catalog.category.domain.AttributeLevel;
import com.furnistore.commons.web.openapi.ApiAudience;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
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

/** Attribute definitions, attached to categories. */
@RestController
@RequestMapping("/api/v1/attributes")
@Tag(name = "Attributes", description = "What can be said about products (material, dimensions) and variant options (fabric, colour)")
@ApiAudience(ApiAudience.Audience.ADMIN)
class AttributeController {

    private final AttributeService attributes;
    private final CategoryApiMapper mapper;

    AttributeController(AttributeService attributes, CategoryApiMapper mapper) {
        this.attributes = attributes;
        this.mapper = mapper;
    }

    @GetMapping
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "List attributes", description = "By code; optionally only product attributes or only variant options.")
    @ApiResponse(responseCode = "200", description = "Attributes")
    List<CategoryDtos.AttributeResponse> list(
            @Parameter(example = "VARIANT") @RequestParam(required = false) @Nullable AttributeLevel level) {
        return mapper.toAttributeResponses(attributes.list(level));
    }

    @GetMapping("/{attributeId}")
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "Get an attribute")
    @ApiResponse(responseCode = "200", description = "The attribute")
    @ApiResponse(responseCode = "404", description = "No such attribute")
    CategoryDtos.AttributeResponse get(@PathVariable UUID attributeId) {
        return mapper.toResponse(attributes.get(attributeId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Create an attribute", description = "ENUM attributes need allowed values; only NUMBER and "
            + "DIMENSIONS have a unit. Attach it to categories with PUT /categories/{id}/attributes.")
    @ApiResponse(responseCode = "201", description = "Attribute created")
    @ApiResponse(responseCode = "400", description = "Invalid definition (VALIDATION_FAILED)")
    @ApiResponse(responseCode = "409", description = "Code in use (DUPLICATE_CODE)")
    CategoryDtos.AttributeResponse create(@Valid @RequestBody CategoryDtos.AttributeRequest request) {
        return mapper.toResponse(attributes.create(request.toCommand()));
    }

    @PutMapping("/{attributeId}")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Update an attribute", description = "Names, unit and choices; code, data type and level are fixed. "
            + "Removing a choice does not change values already stored.")
    @ApiResponse(responseCode = "200", description = "Attribute updated")
    @ApiResponse(responseCode = "409", description = "Changed by someone else (CONCURRENT_MODIFICATION)")
    CategoryDtos.AttributeResponse update(@PathVariable UUID attributeId,
                                          @Valid @RequestBody CategoryDtos.AttributeRequest request) {
        return mapper.toResponse(attributes.update(attributeId, request.toCommand()));
    }

    @PostMapping("/{attributeId}/deactivate")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Deactivate an attribute", description = "No longer accepted on products or variants; stored values stay.")
    @ApiResponse(responseCode = "200", description = "Attribute deactivated")
    CategoryDtos.AttributeResponse deactivate(@PathVariable UUID attributeId) {
        return mapper.toResponse(attributes.deactivate(attributeId));
    }

    @PostMapping("/{attributeId}/reactivate")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Reactivate an attribute")
    @ApiResponse(responseCode = "200", description = "Attribute active")
    CategoryDtos.AttributeResponse reactivate(@PathVariable UUID attributeId) {
        return mapper.toResponse(attributes.reactivate(attributeId));
    }
}
