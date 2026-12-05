package com.furnistore.tenant.tenant.api;

import com.furnistore.commons.web.openapi.ApiAudience;
import com.furnistore.tenant.tenant.application.SettingsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Tenant settings. Logo upload arrives with the file-upload pipeline (Step 8). */
@RestController
@RequestMapping("/api/v1/settings")
@Tag(name = "Settings", description = "Tenant settings: time zone, language, tax number, invoice prefix, policies")
@ApiAudience(ApiAudience.Audience.ADMIN)
class SettingsController {

    private final SettingsService settings;

    SettingsController(SettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    @PreAuthorize("@authz.can('tenant:read')")
    @Operation(summary = "Read settings")
    @ApiResponse(responseCode = "200", description = "Current settings")
    TenantDtos.SettingsResponse get() {
        return TenantDtos.SettingsResponse.of(settings.get());
    }

    @PutMapping
    @PreAuthorize("@authz.can('tenant:update')")
    @Operation(summary = "Update settings", description = "Send the version you read; a newer version means someone "
            + "else saved in between (409 CONCURRENT_MODIFICATION). Needs MFA. The approval threshold must be in the "
            + "tenant's currency.")
    @ApiResponse(responseCode = "200", description = "Saved")
    @ApiResponse(responseCode = "409", description = "Changed by someone else (CONCURRENT_MODIFICATION)")
    @ApiResponse(responseCode = "422", description = "Threshold in another currency (CURRENCY_MISMATCH)")
    TenantDtos.SettingsResponse update(@Valid @RequestBody TenantDtos.SettingsRequest request) {
        return TenantDtos.SettingsResponse.of(settings.update(request.toUpdate()));
    }
}
