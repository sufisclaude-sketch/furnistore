package com.furnistore.tenant.access.api;

import com.furnistore.commons.security.TenantContext;
import com.furnistore.commons.web.problem.ApiProblem;
import com.furnistore.tenant.access.application.AccessService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user's own access. Also the source of access snapshots for the other services. */
@RestController
@RequestMapping("/api/v1/me")
@Tag(name = "Me", description = "The signed-in user's tenant access")
class MeController {

    private final AccessService accessService;

    MeController(AccessService accessService) {
        this.accessService = accessService;
    }

    @GetMapping
    @Operation(
            summary = "Who am I",
            description = """
                    Returns the tenant selected at sign-in, the user's roles, effective permissions and branch \
                    scope. Every user may read their own access; no permission is needed. Other services call \
                    this endpoint with the caller's token to authorize requests.""")
    @ApiResponse(responseCode = "200", description = "The caller's access in the selected tenant")
    @ApiResponse(responseCode = "401", description = "Missing, invalid or expired access token",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ApiProblem.class)))
    @ApiResponse(responseCode = "403", description = "The token selects no tenant (code TENANT_NOT_SELECTED)",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ApiProblem.class)))
    @ApiResponse(responseCode = "429", description = "Too many requests (code RATE_LIMITED)",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ApiProblem.class)))
    @ApiResponse(responseCode = "503", description = "Access model temporarily unavailable",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ApiProblem.class)))
    MeResponse me() {
        TenantContext context = TenantContext.require();
        return MeResponse.of(context, accessService.accessOf(context.userId()));
    }
}
