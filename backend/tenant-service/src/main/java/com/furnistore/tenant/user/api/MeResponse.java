package com.furnistore.tenant.user.api;

import com.furnistore.commons.security.TenantContext;
import com.furnistore.tenant.access.application.AccessService;
import com.furnistore.tenant.branch.application.BranchService;
import com.furnistore.tenant.branch.domain.BranchType;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * The signed-in user's identity and effective access in the selected tenant. Other services read
 * {@code tenantId}, {@code userId}, {@code permissions}, {@code branchIds}, {@code allBranches},
 * {@code tenantStatus} and {@code features} from it as their access snapshot: keep those names.
 */
@Schema(name = "Me", description = "The signed-in user's tenant, roles, permissions and branch scope")
public record MeResponse(
        @Schema(description = "Tenant selected at sign-in", example = "0193a0c0-0000-7000-8000-000000000001")
        UUID tenantId,
        @Schema(description = "Always ACTIVE here: other tenants are refused with TENANT_INACTIVE", example = "ACTIVE")
        String tenantStatus,
        @Schema(description = "User id (identity-provider subject)", example = "0193a0c0-0000-7000-8000-0000000000aa")
        UUID userId,
        @Schema(description = "Login name", example = "demo.manager")
        String username,
        @ArraySchema(schema = @Schema(implementation = Role.class))
        List<Role> roles,
        @ArraySchema(schema = @Schema(description = "Permission code", example = "stock:adjust"))
        List<String> permissions,
        @ArraySchema(schema = @Schema(description = "Branch the user may act on", example = "0193a0c0-0000-7000-8000-0000000000b1"))
        List<UUID> branchIds,
        @Schema(description = "True when at least one role applies to every branch", example = "false")
        boolean allBranches,
        @ArraySchema(schema = @Schema(implementation = Branch.class))
        List<Branch> branches,
        @ArraySchema(schema = @Schema(description = "Feature switched on for the tenant", example = "e-invoicing"))
        List<String> features,
        @Schema(description = "The current session used a second authentication factor", example = "true")
        boolean mfa) {

    @Schema(name = "MeRole", description = "A role the user holds")
    public record Role(
            @Schema(example = "STORE_MANAGER") String code,
            @Schema(example = "Store manager") String name,
            @Schema(description = "Branch the role is limited to; null = every branch",
                    example = "0193a0c0-0000-7000-8000-0000000000b1", nullable = true) @Nullable UUID branchId) {
    }

    @Schema(name = "MeBranch", description = "An active branch the user may work in")
    public record Branch(
            @Schema(example = "0193a0c0-0000-7000-8000-0000000000b1") UUID id,
            @Schema(example = "RYD-01") String code,
            @Schema(example = "Riyadh Showroom") String name,
            @Schema(example = "معرض الرياض", nullable = true) @Nullable String nameAr,
            @Schema(example = "STORE") BranchType type) {
    }

    static MeResponse of(TenantContext context, String tenantStatus, AccessService.AccessView access,
                         List<BranchService.BranchView> branches, Collection<String> features) {
        return new MeResponse(
                context.tenantId(),
                tenantStatus,
                context.userId(),
                context.username(),
                access.roles().stream().map(role -> new Role(role.code(), role.name(), role.branchId())).toList(),
                access.permissions().stream().sorted().toList(),
                access.branchIds().stream().sorted().toList(),
                access.allBranches(),
                branches.stream().filter(BranchService.BranchView::active)
                        .map(b -> new Branch(b.id(), b.code(), b.name(), b.nameAr(), b.type())).toList(),
                features.stream().sorted().toList(),
                context.mfa());
    }
}
