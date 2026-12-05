package com.furnistore.tenant.tenant.api;

import com.furnistore.commons.web.openapi.ApiAudience;
import com.furnistore.tenant.tenant.application.TenantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The signed-in user's own company: profile, plan and usage. */
@RestController
@RequestMapping("/api/v1/tenant")
@Tag(name = "Tenant", description = "The signed-in user's company, plan and usage")
@ApiAudience(ApiAudience.Audience.ADMIN)
class TenantProfileController {

    private final TenantService tenants;

    TenantProfileController(TenantService tenants) {
        this.tenants = tenants;
    }

    @GetMapping
    @PreAuthorize("@authz.can('tenant:read')")
    @Operation(summary = "My company", description = "Profile, plan limits, current usage and enabled features.")
    @ApiResponse(responseCode = "200", description = "The tenant of the signed-in user")
    TenantDtos.TenantProfileResponse get() {
        TenantService.TenantView tenant = tenants.current();
        return new TenantDtos.TenantProfileResponse(tenant.id(), tenant.alias(), tenant.legalName(),
                tenant.country().name(), tenant.currency(), tenant.status().name(), TenantDtos.PlanSummary.of(tenant),
                TenantDtos.UsageResponse.of(tenants.usage()), List.copyOf(tenants.enabledFeatures()));
    }
}
