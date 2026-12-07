package com.furnistore.catalog.pricing.api;

import com.furnistore.catalog.pricing.application.PricingService;
import com.furnistore.catalog.pricing.domain.PriceAmounts;
import com.furnistore.commons.core.money.Money;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class PricingDtos {

    private PricingDtos() {
    }

    @Schema(name = "PriceListRequest", description = "A price list, e.g. WHOLESALE, in the company's currency")
    record PriceListRequest(
            @Schema(description = "Unique in the tenant, fixed once created", example = "WHOLESALE")
            @NotBlank @Pattern(regexp = "^[A-Z0-9][A-Z0-9_-]{0,29}$") String code,
            @Schema(example = "Wholesale") @NotBlank @Size(max = 100) String nameEn,
            @Schema(example = "الجملة", nullable = true) @Nullable @Size(max = 100) String nameAr,
            @Schema(description = "Make it the default list (what tills charge)", example = "false", defaultValue = "false")
            @Nullable Boolean defaultList,
            @Schema(description = "On update: the version you read", example = "0", nullable = true)
            @Nullable @PositiveOrZero Long version) {

        PricingService.PriceListCommand toCommand() {
            return new PricingService.PriceListCommand(code, nameEn, nameAr, Boolean.TRUE.equals(defaultList), version);
        }
    }

    @Schema(name = "PriceList")
    record PriceListResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-00000000a001") UUID id,
            @Schema(example = "RETAIL") String code,
            @Schema(example = "Retail") String nameEn,
            @Schema(example = "التجزئة", nullable = true) @Nullable String nameAr,
            @Schema(example = "SAR") String currency,
            @Schema(example = "true") boolean defaultList,
            @Schema(example = "true") boolean active,
            @Schema(example = "0") long version) {
    }

    @Schema(name = "PriceRequest", description = "The price of one variant; amounts in the list's currency")
    record PriceRequest(
            @Schema(example = "0193a0c0-0000-7000-8000-00000000e001") @NotNull UUID variantId,
            @Schema(description = "What the till charges", example = "{\"amount\": \"4999.0000\", \"currency\": \"SAR\"}")
            @NotNull Money selling,
            @Schema(description = "Maximum retail price (India); selling may not exceed it", nullable = true)
            @Nullable Money mrp,
            @Schema(description = "Lowest price without discount approval; at most selling", nullable = true,
                    example = "{\"amount\": \"4500.0000\", \"currency\": \"SAR\"}")
            @Nullable Money minPrice,
            @Schema(description = "Purchase cost; visible only to price managers and finance", nullable = true,
                    example = "{\"amount\": \"2800.0000\", \"currency\": \"SAR\"}")
            @Nullable Money cost) {

        PricingService.PriceCommand toCommand() {
            return new PricingService.PriceCommand(variantId, new PriceAmounts(selling, mrp, minPrice, cost));
        }
    }

    @Schema(name = "PriceBatchRequest", description = "Up to 200 prices; all are saved or none")
    record PriceBatchRequest(@NotEmpty @Size(max = 200) List<@Valid @NotNull PriceRequest> prices) {
    }

    @Schema(name = "Price")
    public record PriceResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-00000000a101") UUID id,
            @Schema(example = "0193a0c0-0000-7000-8000-00000000a001") UUID priceListId,
            @Schema(example = "0193a0c0-0000-7000-8000-00000000e001") UUID variantId,
            Money selling,
            @Schema(nullable = true) @Nullable Money mrp,
            @Schema(nullable = true) @Nullable Money minPrice,
            @Schema(description = "Only for callers with price:manage or finance:read; otherwise absent", nullable = true)
            @Nullable Money cost,
            @Schema(nullable = true) @Nullable Instant updatedAt,
            @Schema(example = "0") long version) {
    }
}
