package com.furnistore.catalog.brand.api;

import com.furnistore.catalog.brand.application.BrandService;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

final class BrandDtos {

    private BrandDtos() {
    }

    @Schema(name = "BrandRequest", description = "A brand or manufacturer, e.g. Home Centre, or the store's own label")
    record BrandRequest(
            @Schema(description = "Unique in the tenant, fixed once created", example = "NORDHOME")
            @NotBlank @Pattern(regexp = "^[A-Z0-9][A-Z0-9_-]{0,29}$") String code,
            @Schema(example = "Nordhome") @NotBlank @Size(max = 100) String nameEn,
            @Schema(example = "نوردهوم", nullable = true) @Nullable @Size(max = 100) String nameAr,
            @Schema(description = "On update: the version you read", example = "0", nullable = true)
            @Nullable @PositiveOrZero Long version) {

        BrandService.BrandCommand toCommand() {
            return new BrandService.BrandCommand(code, nameEn, nameAr, version);
        }
    }

    @Schema(name = "Brand")
    record BrandResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-00000000b401") UUID id,
            @Schema(example = "NORDHOME") String code,
            @Schema(example = "Nordhome") String nameEn,
            @Schema(example = "نوردهوم", nullable = true) @Nullable String nameAr,
            @Schema(example = "true") boolean active,
            @Schema(example = "0") long version) {
    }
}
