package com.furnistore.catalog.category.api;

import com.furnistore.catalog.category.application.CategoryService;
import com.furnistore.commons.web.openapi.ApiAudience;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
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

/** The category tree (up to 4 levels) and the attributes each category asks for. Tenant-wide. */
@RestController
@Validated
@RequestMapping("/api/v1/categories")
@Tag(name = "Categories", description = "Category tree, e.g. Living room › Sofas › Corner sofas, and category attributes")
@ApiAudience(ApiAudience.Audience.ADMIN)
class CategoryController {

    private final CategoryService categories;
    private final CategoryApiMapper mapper;

    CategoryController(CategoryService categories, CategoryApiMapper mapper) {
        this.categories = categories;
        this.mapper = mapper;
    }

    @GetMapping
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "Category tree", description = "All categories, nested; siblings by sort order and name.")
    @ApiResponse(responseCode = "200", description = "Top-level categories with their subcategories")
    List<CategoryDtos.CategoryNodeResponse> tree() {
        return mapper.toNodeResponses(categories.tree());
    }

    @GetMapping("/{categoryId}")
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "Get a category")
    @ApiResponse(responseCode = "200", description = "The category")
    @ApiResponse(responseCode = "404", description = "No such category")
    CategoryDtos.CategoryResponse get(@PathVariable UUID categoryId) {
        return mapper.toResponse(categories.get(categoryId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Create a category", description = "Under an active parent, at most 4 levels deep.")
    @ApiResponse(responseCode = "201", description = "Category created")
    @ApiResponse(responseCode = "409", description = "Code in use (DUPLICATE_CODE)")
    @ApiResponse(responseCode = "422", description = "Parent inactive, or deeper than 4 levels")
    CategoryDtos.CategoryResponse create(@Valid @RequestBody CategoryDtos.CategoryRequest request) {
        return mapper.toResponse(categories.create(request.toCommand()));
    }

    @PutMapping("/{categoryId}")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Update a category", description = "Names and sort order. Send the version you read; the code "
            + "cannot change and parentId is ignored (use move).")
    @ApiResponse(responseCode = "200", description = "Category updated")
    @ApiResponse(responseCode = "409", description = "Changed by someone else (CONCURRENT_MODIFICATION)")
    CategoryDtos.CategoryResponse update(@PathVariable UUID categoryId,
                                         @Valid @RequestBody CategoryDtos.CategoryRequest request) {
        return mapper.toResponse(categories.update(categoryId, request.toCommand()));
    }

    @PostMapping("/{categoryId}/move")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Move a category", description = "With its whole subtree, under another parent or to the top level.")
    @ApiResponse(responseCode = "200", description = "Category moved")
    @ApiResponse(responseCode = "422", description = "Under itself or one of its subcategories, or deeper than 4 levels")
    CategoryDtos.CategoryResponse move(@PathVariable UUID categoryId, @Valid @RequestBody CategoryDtos.MoveRequest request) {
        return mapper.toResponse(categories.move(categoryId, request.parentId(), request.version()));
    }

    @PostMapping("/{categoryId}/deactivate")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Deactivate a category", description = "New products can no longer be placed in it; existing ones stay.")
    @ApiResponse(responseCode = "200", description = "Category deactivated")
    CategoryDtos.CategoryResponse deactivate(@PathVariable UUID categoryId) {
        return mapper.toResponse(categories.deactivate(categoryId));
    }

    @PostMapping("/{categoryId}/reactivate")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Reactivate a category", description = "Its parent must be active.")
    @ApiResponse(responseCode = "200", description = "Category active")
    CategoryDtos.CategoryResponse reactivate(@PathVariable UUID categoryId) {
        return mapper.toResponse(categories.reactivate(categoryId));
    }

    @GetMapping("/{categoryId}/attributes")
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "Attributes of a category", description = "Set on the category or inherited from its parents; "
            + "what a product form and a variant form show.")
    @ApiResponse(responseCode = "200", description = "Attributes by sort order")
    List<CategoryDtos.EffectiveAttributeResponse> attributes(@PathVariable UUID categoryId) {
        return mapper.toEffectiveResponses(categories.attributes(categoryId));
    }

    @PutMapping("/{categoryId}/attributes")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Set a category's own attributes", description = "Replaces the attributes set directly on the "
            + "category; inherited ones are not affected. Subcategories inherit these.")
    @ApiResponse(responseCode = "200", description = "The category's attributes, with inherited ones")
    @ApiResponse(responseCode = "422", description = "Unknown attribute")
    List<CategoryDtos.EffectiveAttributeResponse> setAttributes(
            @PathVariable UUID categoryId,
            @RequestBody @Size(max = 100) List<CategoryDtos.@Valid CategoryAttributeRequest> request) {
        return mapper.toEffectiveResponses(categories.setAttributes(categoryId,
                request.stream().map(CategoryDtos.CategoryAttributeRequest::toCommand).toList()));
    }
}
