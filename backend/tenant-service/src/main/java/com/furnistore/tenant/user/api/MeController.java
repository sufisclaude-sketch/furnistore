package com.furnistore.tenant.user.api;

import com.furnistore.commons.security.TenantContext;
import com.furnistore.commons.security.access.AccessSnapshot;
import com.furnistore.commons.web.problem.ApiProblem;
import com.furnistore.tenant.access.application.AccessService;
import com.furnistore.tenant.branch.application.BranchService;
import com.furnistore.tenant.tenant.application.TenantService;
import com.furnistore.tenant.user.application.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The signed-in user's own access. Also the source of access snapshots for the other services. */
@RestController
@RequestMapping("/api/v1/me")
@Tag(name = "Me", description = "The signed-in user's tenant access")
class MeController {

    private final AccessService accessService;
    private final BranchService branchService;
    private final TenantService tenantService;
    private final UserService userService;

    MeController(AccessService accessService, BranchService branchService, TenantService tenantService,
                 UserService userService) {
        this.accessService = accessService;
        this.branchService = branchService;
        this.tenantService = tenantService;
        this.userService = userService;
    }

    @GetMapping
    @Operation(
            summary = "Who am I",
            description = """
                    Returns the tenant selected at sign-in, the user's roles, effective permissions, branch \
                    scope, the active branches they may work in and the tenant's features. Every user may read \
                    their own access; no permission is needed. The first call after an invitation marks the \
                    membership active. Other services call this endpoint with the caller's token to authorize \
                    requests.""")
    @ApiResponse(responseCode = "200", description = "The caller's access in the selected tenant")
    @ApiResponse(responseCode = "401", description = "Missing, invalid or expired access token",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ApiProblem.class)))
    @ApiResponse(responseCode = "403", description = "The token selects no tenant (TENANT_NOT_SELECTED) or the tenant is not active (TENANT_INACTIVE)",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ApiProblem.class)))
    @ApiResponse(responseCode = "429", description = "Too many requests (code RATE_LIMITED)",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ApiProblem.class)))
    @ApiResponse(responseCode = "503", description = "Access model temporarily unavailable",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ApiProblem.class)))
    MeResponse me() {
        TenantContext context = TenantContext.require();
        AccessService.AccessView access = accessService.accessOf(context.userId());
        if (!access.roles().isEmpty()) {
            userService.markSignedIn(context.userId());
        }
        List<BranchService.BranchView> branches = access.roles().isEmpty() ? List.of() : branchService.list();
        return MeResponse.of(context, AccessSnapshot.ACTIVE, access, branches, tenantService.enabledFeatures());
    }
}
