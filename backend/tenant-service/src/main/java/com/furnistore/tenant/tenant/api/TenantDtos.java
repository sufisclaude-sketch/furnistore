package com.furnistore.tenant.tenant.api;

import com.furnistore.commons.core.money.Money;
import com.furnistore.tenant.plan.domain.PlanLimits;
import com.furnistore.tenant.tenant.application.PlatformTenantService;
import com.furnistore.tenant.tenant.application.SettingsService;
import com.furnistore.tenant.tenant.application.TenantService;
import com.furnistore.tenant.tenant.application.UsageCounter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Request and response bodies of the tenant, settings and platform tenant endpoints. */
public final class TenantDtos {

    private TenantDtos() {
    }

    @Schema(name = "PlanSummary", description = "The tenant's plan and its limits (null = unlimited)")
    public record PlanSummary(
            @Schema(example = "GROWTH") String code,
            @Schema(example = "Growth") String name,
            @Schema(example = "10", nullable = true) @Nullable Integer maxBranches,
            @Schema(example = "50", nullable = true) @Nullable Integer maxUsers,
            @Schema(example = "20000", nullable = true) @Nullable Integer maxSkus) {

        static PlanSummary of(TenantService.TenantView tenant) {
            PlanLimits limits = tenant.plan().limits();
            return new PlanSummary(tenant.plan().code(), tenant.plan().name(), limits.maxBranches(),
                    limits.maxUsers(), limits.maxSkus());
        }
    }

    @Schema(name = "TenantUsage", description = "How much of the plan the tenant uses")
    public record UsageResponse(
            @Schema(description = "Active branches and warehouses", example = "3") long branches,
            @Schema(description = "Invited and active users", example = "12") long users) {

        static UsageResponse of(TenantService.Usage usage) {
            return new UsageResponse(usage.of(UsageCounter.Resource.BRANCHES), usage.of(UsageCounter.Resource.USERS));
        }
    }

    @Schema(name = "TenantProfile", description = "The signed-in user's company")
    public record TenantProfileResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-000000000001") UUID id,
            @Schema(example = "al-noor-furniture") String alias,
            @Schema(example = "Al Noor Furniture Trading Co.") String legalName,
            @Schema(example = "SA", allowableValues = {"SA", "IN"}) String country,
            @Schema(example = "SAR") String currency,
            @Schema(example = "ACTIVE") String status,
            PlanSummary plan,
            UsageResponse usage,
            @ArraySchema(schema = @Schema(example = "mobile-pos")) List<String> features) {
    }

    @Schema(name = "PlatformTenant", description = "A tenant as the SaaS owner sees it")
    public record PlatformTenantResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-000000000001") UUID id,
            @Schema(example = "al-noor-furniture") String alias,
            @Schema(example = "Al Noor Furniture Trading Co.") String legalName,
            @Schema(example = "SA") String country,
            @Schema(example = "SAR") String currency,
            @Schema(example = "ACTIVE", allowableValues = {"PROVISIONING", "FAILED", "ACTIVE", "SUSPENDED", "CLOSED"}) String status,
            @Schema(description = "Onboarding step that failed, when status is FAILED", example = "IDENTITY_ORGANIZATION",
                    nullable = true) @Nullable String failedStep,
            @Schema(description = "Linked to a Keycloak organization", example = "true") boolean identityLinked,
            PlanSummary plan,
            @Schema(description = "Present on single-tenant reads", nullable = true) @Nullable UsageResponse usage,
            @ArraySchema(schema = @Schema(example = "mobile-pos")) @Nullable List<String> features,
            @Schema(example = "2026-12-05T08:30:00Z", nullable = true) @Nullable Instant createdAt,
            @Schema(example = "4") long version) {

        public static PlatformTenantResponse of(TenantService.TenantView tenant) {
            return new PlatformTenantResponse(tenant.id(), tenant.alias(), tenant.legalName(), tenant.country().name(),
                    tenant.currency(), tenant.status().name(), tenant.failedStep(), tenant.idpOrganizationId() != null,
                    PlanSummary.of(tenant), null, null, tenant.createdAt(), tenant.version());
        }

        public static PlatformTenantResponse of(PlatformTenantService.TenantDetails details) {
            TenantService.TenantView tenant = details.tenant();
            return new PlatformTenantResponse(tenant.id(), tenant.alias(), tenant.legalName(), tenant.country().name(),
                    tenant.currency(), tenant.status().name(), tenant.failedStep(), tenant.idpOrganizationId() != null,
                    PlanSummary.of(tenant), UsageResponse.of(details.usage()), List.copyOf(details.features()),
                    tenant.createdAt(), tenant.version());
        }
    }

    @Schema(name = "SuspendTenantRequest")
    public record SuspendRequest(
            @Schema(description = "Why (kept in the tenant's audit log)", example = "Subscription unpaid since 2026-11-01")
            @NotBlank @Size(max = 200) String reason) {
    }

    @Schema(name = "ChangePlanRequest")
    public record ChangePlanRequest(@Schema(example = "ENTERPRISE") @NotBlank String planCode) {
    }

    @Schema(name = "FeatureFlagRequest")
    public record FeatureRequest(@Schema(example = "true") @NotNull Boolean enabled) {
    }

    @Schema(name = "Settings", description = "Tenant settings")
    public record SettingsResponse(
            @Schema(example = "Asia/Riyadh") String timezone,
            @Schema(example = "ar", allowableValues = {"en", "ar"}) String defaultLocale,
            @Schema(description = "VAT number (KSA) or GSTIN (India)", example = "310123456700003", nullable = true)
            @Nullable String taxRegistrationNumber,
            @Schema(example = "RYD") String invoicePrefix,
            @Schema(example = "false") boolean allowNegativeStock,
            @Schema(description = "Stock adjustments worth more need approval", nullable = true) @Nullable Money adjustmentApprovalThreshold,
            @Schema(description = "Discounts above this percent need approval", example = "10.00", nullable = true)
            @Nullable BigDecimal discountApprovalPercent,
            @Schema(example = "false") boolean hasLogo,
            @Schema(description = "Send back on update (optimistic locking)", example = "2") long version) {

        static SettingsResponse of(SettingsService.SettingsView view) {
            return new SettingsResponse(view.timezone(), view.defaultLocale(), view.taxRegistrationNumber(),
                    view.invoicePrefix(), view.allowNegativeStock(), view.adjustmentApprovalThreshold(),
                    view.discountApprovalPercent(), view.hasLogo(), view.version());
        }
    }

    @Schema(name = "UpdateSettingsRequest")
    public record SettingsRequest(
            @Schema(example = "Asia/Riyadh") @NotBlank @Size(max = 60) String timezone,
            @Schema(example = "ar", allowableValues = {"en", "ar"}) @NotBlank @Pattern(regexp = "^(en|ar)$") String defaultLocale,
            @Schema(example = "310123456700003", nullable = true) @Nullable @Size(max = 20)
            @Pattern(regexp = "^[A-Z0-9]*$") String taxRegistrationNumber,
            @Schema(example = "RYD") @NotBlank @Pattern(regexp = "^[A-Z0-9-]{1,10}$") String invoicePrefix,
            @Schema(example = "false") boolean allowNegativeStock,
            @Schema(nullable = true) @Nullable @Valid Money adjustmentApprovalThreshold,
            @Schema(example = "10.00", nullable = true) @Nullable @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2)
            BigDecimal discountApprovalPercent,
            @Schema(description = "The version you read", example = "2") @PositiveOrZero long version) {

        SettingsService.SettingsUpdate toUpdate() {
            return new SettingsService.SettingsUpdate(timezone, defaultLocale, taxRegistrationNumber, invoicePrefix,
                    allowNegativeStock, adjustmentApprovalThreshold, discountApprovalPercent, version);
        }
    }
}
