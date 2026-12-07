package com.furnistore.catalog.category.api;

import com.furnistore.catalog.category.application.AttributeService;
import com.furnistore.catalog.category.application.CategoryService;
import com.furnistore.catalog.category.domain.AllowedValue;
import com.furnistore.catalog.category.domain.AttributeDataType;
import com.furnistore.catalog.category.domain.AttributeLevel;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/** Request and response bodies of the category and attribute endpoints. */
final class CategoryDtos {

    static final String CODE = "^[A-Z0-9][A-Z0-9_-]{0,29}$";

    private CategoryDtos() {
    }

    @Schema(name = "CategoryRequest", description = "A category, e.g. Sofas under Living room")
    record CategoryRequest(
            @Schema(description = "Unique in the tenant, fixed once created", example = "SOFAS")
            @NotBlank @Pattern(regexp = CODE) String code,
            @Schema(example = "Sofas") @NotBlank @Size(max = 100) String nameEn,
            @Schema(example = "كنب", nullable = true) @Nullable @Size(max = 100) String nameAr,
            @Schema(description = "Order among its siblings", example = "10", defaultValue = "0")
            @Nullable @Min(0) @Max(10_000) Integer sortOrder,
            @Schema(description = "On create: the parent category (none = top level). To change it later, use move.",
                    example = "0193a0c0-0000-7000-8000-00000000ca01", nullable = true) @Nullable UUID parentId,
            @Schema(description = "On update: the version you read", example = "0", nullable = true)
            @Nullable @PositiveOrZero Long version) {

        CategoryService.CategoryCommand toCommand() {
            return new CategoryService.CategoryCommand(parentId, code, nameEn, nameAr, sortOrder == null ? 0 : sortOrder,
                    version);
        }
    }

    @Schema(name = "CategoryMoveRequest")
    record MoveRequest(
            @Schema(description = "New parent; none = top level", example = "0193a0c0-0000-7000-8000-00000000ca01",
                    nullable = true) @Nullable UUID parentId,
            @Schema(description = "The version you read", example = "2", nullable = true)
            @Nullable @PositiveOrZero Long version) {
    }

    @Schema(name = "Category")
    record CategoryResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-00000000ca02") UUID id,
            @Schema(example = "0193a0c0-0000-7000-8000-00000000ca01", nullable = true) @Nullable UUID parentId,
            @Schema(example = "SOFAS") String code,
            @Schema(example = "Sofas") String nameEn,
            @Schema(example = "كنب", nullable = true) @Nullable String nameAr,
            @Schema(description = "1 = top level; at most 4", example = "2") int depth,
            @Schema(example = "10") int sortOrder,
            @Schema(example = "true") boolean active,
            @Schema(example = "0") long version) {
    }

    @Schema(name = "CategoryNode", description = "A category with its subcategories")
    record CategoryNodeResponse(CategoryResponse category, List<CategoryNodeResponse> children) {
    }

    @Schema(name = "CategoryAttributeRequest", description = "An attribute the category asks for")
    record CategoryAttributeRequest(
            @Schema(example = "0193a0c0-0000-7000-8000-00000000a701") @NotNull UUID attributeId,
            @Schema(description = "Must be filled in before a product (PRODUCT level) or on every variant (VARIANT level)",
                    example = "true") boolean required,
            @Schema(example = "1") @Min(0) @Max(10_000) int sortOrder) {

        CategoryService.CategoryAttributeCommand toCommand() {
            return new CategoryService.CategoryAttributeCommand(attributeId, required, sortOrder);
        }
    }

    @Schema(name = "EffectiveAttribute", description = "An attribute of a category, set on it or inherited from a parent")
    record EffectiveAttributeResponse(
            AttributeResponse attribute,
            @Schema(example = "true") boolean required,
            @Schema(example = "1") int sortOrder,
            @Schema(description = "The category it is set on (this one or a parent)",
                    example = "0193a0c0-0000-7000-8000-00000000ca01") UUID definedOn) {
    }

    @Schema(name = "AllowedValue", description = "A choice of an ENUM attribute")
    record AllowedValueDto(
            @Schema(example = "TEAK") @NotBlank @Size(max = 40) String value,
            @Schema(example = "Teak") @NotBlank @Size(max = 100) String labelEn,
            @Schema(example = "ساج", nullable = true) @Nullable @Size(max = 100) String labelAr) {

        AllowedValue toValue() {
            return new AllowedValue(value, labelEn, labelAr);
        }
    }

    @Schema(name = "AttributeRequest", description = """
            An attribute, e.g. material (ENUM, PRODUCT level) or fabric (ENUM, VARIANT level = a variant option). \
            Code, data type and level are fixed once created.""", example = """
            {"code": "material", "nameEn": "Material", "nameAr": "الخامة", "dataType": "ENUM", "level": "PRODUCT",
             "allowedValues": [{"value": "TEAK", "labelEn": "Teak", "labelAr": "ساج"},
                               {"value": "OAK", "labelEn": "Oak", "labelAr": "بلوط"}]}""")
    record AttributeRequest(
            @Schema(description = "Key in product attributes or variant options", example = "material")
            @NotBlank @Pattern(regexp = "^[a-z][a-z0-9_]{0,39}$") String code,
            @Schema(example = "Material") @NotBlank @Size(max = 100) String nameEn,
            @Schema(example = "الخامة", nullable = true) @Nullable @Size(max = 100) String nameAr,
            @Schema(example = "ENUM") @NotNull AttributeDataType dataType,
            @Schema(example = "PRODUCT") @NotNull AttributeLevel level,
            @Schema(description = "NUMBER and DIMENSIONS only, e.g. cm", nullable = true)
            @Nullable @Size(max = 20) String unit,
            @Schema(description = "ENUM only") @Nullable @Valid @Size(max = 200) List<AllowedValueDto> allowedValues,
            @Schema(description = "On update: the version you read", example = "0", nullable = true)
            @Nullable @PositiveOrZero Long version) {

        AttributeService.AttributeCommand toCommand() {
            return new AttributeService.AttributeCommand(code, nameEn, nameAr, dataType, level, unit,
                    allowedValues == null ? List.of() : allowedValues.stream().map(AllowedValueDto::toValue).toList(),
                    version);
        }
    }

    @Schema(name = "Attribute")
    record AttributeResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-00000000a701") UUID id,
            @Schema(example = "material") String code,
            @Schema(example = "Material") String nameEn,
            @Schema(example = "الخامة", nullable = true) @Nullable String nameAr,
            @Schema(example = "ENUM") AttributeDataType dataType,
            @Schema(example = "PRODUCT") AttributeLevel level,
            @Schema(description = "NUMBER and DIMENSIONS only", nullable = true) @Nullable String unit,
            List<AllowedValueDto> allowedValues,
            @Schema(example = "true") boolean active,
            @Schema(example = "0") long version) {
    }
}
