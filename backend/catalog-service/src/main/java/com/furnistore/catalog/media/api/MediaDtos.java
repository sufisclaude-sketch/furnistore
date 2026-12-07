package com.furnistore.catalog.media.api;

import com.furnistore.catalog.media.application.ImageService;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

public final class MediaDtos {

    private MediaDtos() {
    }

    @Schema(name = "Image", description = "A product image; the URL is signed and short-lived")
    public record ImageResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-00000000d001") UUID id,
            @Schema(example = "0193a0c0-0000-7000-8000-00000000f001") UUID productId,
            @Schema(description = "The variant shown, if any", nullable = true) @Nullable UUID variantId,
            @Schema(example = "image/jpeg") String contentType,
            @Schema(example = "482113") long sizeBytes,
            @Schema(example = "0") int sortOrder,
            @Schema(example = "true") boolean primary,
            @Schema(example = "Oslo sofa in grey velvet, front view", nullable = true) @Nullable String altEn,
            @Schema(example = "كنبة أوسلو مخمل رمادي، منظر أمامي", nullable = true) @Nullable String altAr,
            @Schema(description = "Presigned GET URL; valid until urlExpiresAt")
            URI url,
            @Schema(example = "2026-12-05T09:35:00Z") Instant urlExpiresAt,
            @Schema(example = "0") long version) {
    }

    @Schema(name = "ImageUpdateRequest")
    record ImageUpdateRequest(
            @Schema(description = "The variant shown; none = the product in general", nullable = true)
            @Nullable UUID variantId,
            @Schema(example = "1") @Min(0) @Max(100) int sortOrder,
            @Schema(description = "Make this the product's main image", example = "false") boolean primary,
            @Schema(example = "Oslo sofa in grey velvet, side view", nullable = true) @Nullable @Size(max = 200) String altEn,
            @Schema(example = "كنبة أوسلو مخمل رمادي، منظر جانبي", nullable = true) @Nullable @Size(max = 200) String altAr,
            @Schema(description = "The version you read", example = "0", nullable = true) @Nullable @PositiveOrZero Long version) {

        ImageService.ImageUpdate toUpdate() {
            return new ImageService.ImageUpdate(variantId, sortOrder, primary, altEn, altAr, version);
        }
    }
}
