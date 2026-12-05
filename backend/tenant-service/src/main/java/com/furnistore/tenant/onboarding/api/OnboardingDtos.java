package com.furnistore.tenant.onboarding.api;

import com.furnistore.tenant.branch.application.BranchService;
import com.furnistore.tenant.branch.domain.Address;
import com.furnistore.tenant.branch.domain.BranchType;
import com.furnistore.tenant.onboarding.application.OnboardingService;
import com.furnistore.tenant.tenant.api.TenantDtos;
import com.furnistore.tenant.tenant.domain.Country;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/** Request and response bodies of the onboarding endpoints. */
final class OnboardingDtos {

    private OnboardingDtos() {
    }

    @Schema(name = "OnboardingAdmin", description = "The tenant's first administrator")
    record AdminRequest(
            @Schema(example = "owner@alnoor-furniture.example") @NotBlank @Email @Size(max = 254) String email,
            @Schema(example = "Faisal") @NotBlank @Size(max = 60) String firstName,
            @Schema(example = "Al-Qahtani") @NotBlank @Size(max = 60) String lastName) {

        OnboardingService.AdminUser toAdmin() {
            return new OnboardingService.AdminUser(email.trim(), firstName.trim(), lastName.trim());
        }
    }

    @Schema(name = "OnboardingBranch", description = "The tenant's first branch; more can be added later")
    record FirstBranchRequest(
            @Schema(example = "RYD-01") @NotBlank @Pattern(regexp = "^[A-Z0-9][A-Z0-9-]{0,19}$") String code,
            @Schema(example = "Riyadh Showroom") @NotBlank @Size(max = 100) String name,
            @Schema(example = "معرض الرياض", nullable = true) @Nullable @Size(max = 100) String nameAr,
            @Schema(example = "STORE") @NotNull BranchType type,
            @Schema(description = "IANA time zone; defaults to the country's", example = "Asia/Riyadh", nullable = true)
            @Nullable @Size(max = 60) String timezone,
            @Schema(example = "Riyadh", nullable = true) @Nullable @Size(max = 80) String city,
            @Schema(description = "In India the two-digit GST state code (required there)", example = "29", nullable = true)
            @Nullable @Pattern(regexp = "^[A-Z0-9-]{1,10}$") String stateCode) {

        BranchService.BranchCommand toCommand() {
            return new BranchService.BranchCommand(code, name, nameAr, type, timezone,
                    new Address(null, null, city, stateCode, null), null);
        }
    }

    @Schema(name = "OnboardingRequest", description = "A new store company")
    record OnboardingRequest(
            @Schema(description = "Unique short name, also the sign-in organization", example = "al-noor-furniture")
            @NotBlank @Pattern(regexp = "^[a-z0-9][a-z0-9-]{1,38}[a-z0-9]$") String alias,
            @Schema(example = "Al Noor Furniture Trading Co.") @NotBlank @Size(max = 200) String legalName,
            @Schema(description = "Fixes currency, tax regime and e-invoicing; cannot change later", example = "SA")
            @NotNull Country country,
            @Schema(example = "GROWTH") @NotBlank @Size(max = 40) String planCode,
            @Valid @NotNull FirstBranchRequest firstBranch,
            @Valid @NotNull AdminRequest admin) {

        OnboardingService.OnboardingCommand toCommand() {
            return new OnboardingService.OnboardingCommand(alias, legalName.trim(), country, planCode,
                    firstBranch.toCommand(), admin.toAdmin());
        }
    }

    @Schema(name = "OnboardingResult")
    record OnboardingResponse(
            TenantDtos.PlatformTenantResponse tenant,
            @Schema(description = "The administrator's user id", example = "0193a0c0-0000-7000-8000-0000000000ad") UUID adminUserId,
            @Schema(description = "Set-up e-mail (new account) or invitation (existing account) sent; false if "
                    + "none was needed or sending failed (send it again with admin-invite)",
                    example = "true") boolean setupEmailSent) {

        static OnboardingResponse of(OnboardingService.OnboardingResult result) {
            return new OnboardingResponse(TenantDtos.PlatformTenantResponse.of(result.tenant()), result.adminUserId(),
                    result.setupEmailSent());
        }
    }
}
