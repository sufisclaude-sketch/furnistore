package com.furnistore.tenant.onboarding.api;

import com.furnistore.commons.web.openapi.ApiAudience;
import com.furnistore.tenant.onboarding.application.OnboardingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Onboarding of store companies by the platform administrator. */
@RestController
@RequestMapping("/api/v1/platform/tenants")
@Tag(name = "Platform: tenants", description = "Tenant register, suspension, plans and feature flags (SaaS owner only)")
@ApiAudience(ApiAudience.Audience.PLATFORM)
class PlatformOnboardingController {

    private final OnboardingService onboarding;

    PlatformOnboardingController(OnboardingService onboarding) {
        this.onboarding = onboarding;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.can('platform:tenant:manage')")
    @Operation(summary = "Onboard a tenant", description = """
            Creates the tenant, its sign-in organization, settings for the country, the first branch, the \
            built-in roles and the first administrator. A new account gets an e-mail to set a password and enrol \
            a second factor; someone who already has an account (they work for another company) gets an \
            invitation to join instead and becomes a member by accepting it. If a step fails the tenant is left \
            FAILED with the step name: send the same request again \
            (same alias) to resume. Needs MFA.""")
    @ApiResponse(responseCode = "201", description = "Tenant active")
    @ApiResponse(responseCode = "409", description = "Alias taken (TENANT_ALIAS_TAKEN)")
    @ApiResponse(responseCode = "502", description = "Stopped at a step (ONBOARDING_INCOMPLETE); repeat the request to resume")
    OnboardingDtos.OnboardingResponse onboard(@Valid @RequestBody OnboardingDtos.OnboardingRequest request) {
        return OnboardingDtos.OnboardingResponse.of(onboarding.onboard(request.toCommand()));
    }

    @PostMapping("/{tenantId}/admin-invite")
    @PreAuthorize("@authz.can('platform:tenant:manage')")
    @Operation(summary = "Invite a tenant administrator", description = """
            Makes the person a TENANT_ADMIN of an active tenant and sends the set-up e-mail (new account) or \
            the invitation (existing account): to replace an administrator who left, or to send the first \
            administrator's e-mail again. Needs MFA.""")
    @ApiResponse(responseCode = "200", description = "Administrator invited")
    @ApiResponse(responseCode = "409", description = "Tenant not active (INVALID_TENANT_STATE)")
    OnboardingDtos.OnboardingResponse inviteAdmin(@PathVariable UUID tenantId,
                                                  @Valid @RequestBody OnboardingDtos.AdminRequest request) {
        return OnboardingDtos.OnboardingResponse.of(onboarding.inviteAdmin(tenantId, request.toAdmin()));
    }
}
