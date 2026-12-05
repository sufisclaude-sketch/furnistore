package com.furnistore.tenant.access.api;

import com.furnistore.commons.security.Permissions;
import com.furnistore.tenant.access.application.RoleService;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Request and response bodies of the role endpoints. */
final class RoleDtos {

    private RoleDtos() {
    }

    @Schema(name = "RoleCreateRequest", description = "A custom role")
    record RoleCreateRequest(
            @Schema(description = "Unique code, fixed once created", example = "SENIOR_SALES")
            @NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{1,39}$") String code,
            @Schema(example = "Senior sales associate") @NotBlank @Size(max = 80) String name,
            @ArraySchema(schema = @Schema(example = "discount:approve"))
            @NotNull @Size(max = 100) Set<@NotBlank String> permissions) {
    }

    @Schema(name = "RoleUpdateRequest")
    record RoleUpdateRequest(
            @Schema(example = "Senior sales associate") @NotBlank @Size(max = 80) String name,
            @ArraySchema(schema = @Schema(example = "invoice:create"))
            @NotNull @Size(max = 100) Set<@NotBlank String> permissions,
            @Schema(description = "The version you read", example = "0", nullable = true) @Nullable @PositiveOrZero Long version) {
    }

    @Schema(name = "Role")
    record RoleResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-0000000000c1") UUID id,
            @Schema(example = "STORE_MANAGER") String code,
            @Schema(example = "Store manager") String name,
            @Schema(description = "Built-in roles are read-only", example = "true") boolean builtIn,
            @ArraySchema(schema = @Schema(example = "stock:adjust")) List<String> permissions,
            @Schema(description = "Users holding the role", example = "3") long assignedUsers,
            @Schema(example = "0") long version) {

        static RoleResponse of(RoleService.RoleView role) {
            return new RoleResponse(role.id(), role.code(), role.name(), role.builtIn(),
                    role.permissions().stream().sorted().toList(), role.assignedUsers(), role.version());
        }
    }

    @Schema(name = "Permission", description = "A permission that tenant roles may grant")
    record PermissionResponse(
            @Schema(example = "invoice:void") String code,
            @Schema(description = "Area the permission belongs to", example = "invoice") String area,
            @Schema(description = "Only usable in a session with a second factor (MFA)", example = "true") boolean requiresMfa) {

        static PermissionResponse of(String code) {
            return new PermissionResponse(code, code.substring(0, code.indexOf(':')), Permissions.requiresMfa(code));
        }
    }

    @Schema(name = "RoleAssignment", description = "A role a user holds, for one branch or every branch")
    record AssignmentDto(
            @Schema(example = "STORE_MANAGER") @NotBlank @Size(max = 40) String roleCode,
            @Schema(description = "Branch the role is limited to; null = every branch",
                    example = "0193a0c0-0000-7000-8000-0000000000b1", nullable = true) @Nullable UUID branchId) {

        RoleService.Assignment toAssignment() {
            return new RoleService.Assignment(roleCode, branchId);
        }

        static AssignmentDto of(RoleService.Assignment assignment) {
            return new AssignmentDto(assignment.roleCode(), assignment.branchId());
        }
    }

    @Schema(name = "RoleAssignments", description = "The complete set of a user's role assignments")
    record AssignmentsRequest(@NotNull @Size(max = 50) List<@Valid @NotNull AssignmentDto> assignments) {
    }
}
