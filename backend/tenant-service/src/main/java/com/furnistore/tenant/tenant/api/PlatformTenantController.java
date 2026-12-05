package com.furnistore.tenant.tenant.api;

import com.furnistore.commons.web.api.PageResponse;
import com.furnistore.commons.web.openapi.ApiAudience;
import com.furnistore.tenant.tenant.application.PlatformTenantService;
import com.furnistore.tenant.tenant.domain.TenantStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The tenant register for the SaaS owner (PLATFORM_SUPER_ADMIN with MFA). Onboarding: OnboardingController. */
@RestController
@RequestMapping("/api/v1/platform/tenants")
@Tag(name = "Platform: tenants", description = "Tenant register, suspension, plans and feature flags (SaaS owner only)")
@ApiAudience(ApiAudience.Audience.PLATFORM)
class PlatformTenantController {

    private final PlatformTenantService tenants;

    PlatformTenantController(PlatformTenantService tenants) {
        this.tenants = tenants;
    }

    @GetMapping
    @PreAuthorize("@authz.can('platform:tenant:manage')")
    @Operation(summary = "List tenants", description = "Newest first; optionally filtered by status.")
    @ApiResponse(responseCode = "200", description = "One page of tenants")
    PageResponse<TenantDtos.PlatformTenantResponse> list(
            @Parameter(example = "ACTIVE") @RequestParam(required = false) @Nullable TenantStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return PageResponse.of(tenants.list(status, PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"))),
                TenantDtos.PlatformTenantResponse::of);
    }

    @GetMapping("/{tenantId}")
    @PreAuthorize("@authz.can('platform:tenant:manage')")
    @Operation(summary = "Get a tenant", description = "With usage against the plan and enabled features.")
    @ApiResponse(responseCode = "200", description = "The tenant")
    @ApiResponse(responseCode = "404", description = "No such tenant")
    TenantDtos.PlatformTenantResponse get(@PathVariable UUID tenantId) {
        return TenantDtos.PlatformTenantResponse.of(tenants.details(tenantId));
    }

    @PostMapping("/{tenantId}/suspend")
    @PreAuthorize("@authz.can('platform:tenant:manage')")
    @Operation(summary = "Suspend a tenant", description = "Every request of the tenant's users is refused with 403 "
            + "TENANT_INACTIVE within seconds (event) and at most after the access-cache TTL. Data is kept.")
    @ApiResponse(responseCode = "200", description = "Suspended")
    @ApiResponse(responseCode = "409", description = "Tenant is not ACTIVE (INVALID_TENANT_STATE)")
    TenantDtos.PlatformTenantResponse suspend(@PathVariable UUID tenantId, @Valid @RequestBody TenantDtos.SuspendRequest request) {
        return TenantDtos.PlatformTenantResponse.of(tenants.suspend(tenantId, request.reason()));
    }

    @PostMapping("/{tenantId}/reactivate")
    @PreAuthorize("@authz.can('platform:tenant:manage')")
    @Operation(summary = "Reactivate a suspended tenant")
    @ApiResponse(responseCode = "200", description = "Active again")
    @ApiResponse(responseCode = "409", description = "Tenant is not SUSPENDED (INVALID_TENANT_STATE)")
    TenantDtos.PlatformTenantResponse reactivate(@PathVariable UUID tenantId) {
        return TenantDtos.PlatformTenantResponse.of(tenants.reactivate(tenantId));
    }

    @PutMapping("/{tenantId}/plan")
    @PreAuthorize("@authz.can('platform:tenant:manage')")
    @Operation(summary = "Change the tenant's plan", description = "A downgrade is refused while the tenant uses more "
            + "branches or users than the new plan allows.")
    @ApiResponse(responseCode = "200", description = "Plan changed")
    @ApiResponse(responseCode = "409", description = "Usage above the new plan's limits (PLAN_LIMIT_REACHED)")
    TenantDtos.PlatformTenantResponse changePlan(@PathVariable UUID tenantId,
                                                 @Valid @RequestBody TenantDtos.ChangePlanRequest request) {
        return TenantDtos.PlatformTenantResponse.of(tenants.changePlan(tenantId, request.planCode()));
    }

    @PutMapping("/{tenantId}/features/{flag}")
    @PreAuthorize("@authz.can('platform:tenant:manage')")
    @Operation(summary = "Switch a feature on or off for a tenant")
    @ApiResponse(responseCode = "200", description = "Feature set")
    TenantDtos.PlatformTenantResponse setFeature(
            @PathVariable UUID tenantId,
            @Parameter(example = "mobile-pos") @PathVariable @Pattern(regexp = "^[a-z][a-z0-9-]{1,63}$") String flag,
            @Valid @RequestBody TenantDtos.FeatureRequest request) {
        return TenantDtos.PlatformTenantResponse.of(tenants.setFeature(tenantId, flag, request.enabled()));
    }
}
