package com.furnistore.tenant.plan.api;

import com.furnistore.tenant.plan.application.PlanService;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/** Request and response bodies of the plan endpoints. */
final class PlanDtos {

    private PlanDtos() {
    }

    @Schema(name = "PlanRequest", description = "A subscription plan; a missing limit means unlimited")
    record PlanRequest(
            @Schema(description = "Stable code, upper case", example = "GROWTH") @NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{1,31}$") String code,
            @Schema(example = "Growth") @NotBlank @Size(max = 80) String name,
            @Schema(description = "Maximum active branches", example = "10", nullable = true) @Positive @Nullable Integer maxBranches,
            @Schema(description = "Maximum active users", example = "50", nullable = true) @Positive @Nullable Integer maxUsers,
            @Schema(description = "Maximum product variants (SKUs)", example = "20000", nullable = true) @Positive @Nullable Integer maxSkus,
            @Schema(description = "Offered to new tenants", example = "true", defaultValue = "true") @Nullable Boolean active) {
    }

    @Schema(name = "Plan", description = "A subscription plan and its limits (null = unlimited)")
    record PlanResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-00000000a002") UUID id,
            @Schema(example = "GROWTH") String code,
            @Schema(example = "Growth") String name,
            @Schema(example = "10", nullable = true) @Nullable Integer maxBranches,
            @Schema(example = "50", nullable = true) @Nullable Integer maxUsers,
            @Schema(example = "20000", nullable = true) @Nullable Integer maxSkus,
            @Schema(example = "true") boolean active,
            @Schema(description = "Optimistic-lock version", example = "3") long version) {

        static PlanResponse of(PlanService.PlanView plan) {
            return new PlanResponse(plan.id(), plan.code(), plan.name(), plan.limits().maxBranches(),
                    plan.limits().maxUsers(), plan.limits().maxSkus(), plan.active(), plan.version());
        }
    }
}
