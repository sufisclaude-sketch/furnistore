package com.furnistore.tenant.user.api;

import com.furnistore.tenant.access.application.RoleService;
import com.furnistore.tenant.user.application.UserService;
import com.furnistore.tenant.user.domain.TenantUserStatus;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Request and response bodies of the user endpoints. */
final class UserDtos {

    private UserDtos() {
    }

    @Schema(name = "UserRoleAssignment", description = "A role a user holds, for one branch or every branch")
    record AssignmentDto(
            @Schema(example = "SALES_ASSOCIATE") @NotBlank @Size(max = 40) String roleCode,
            @Schema(description = "Branch the role is limited to; null = every branch",
                    example = "0193a0c0-0000-7000-8000-0000000000b1", nullable = true) @Nullable UUID branchId) {

        RoleService.Assignment toAssignment() {
            return new RoleService.Assignment(roleCode, branchId);
        }

        static AssignmentDto of(RoleService.Assignment assignment) {
            return new AssignmentDto(assignment.roleCode(), assignment.branchId());
        }

        static List<RoleService.Assignment> toAssignments(List<AssignmentDto> dtos) {
            return dtos.stream().map(AssignmentDto::toAssignment).toList();
        }
    }

    @Schema(name = "InviteUserRequest", description = "Invite a person to the tenant by e-mail")
    record InviteRequest(
            @Schema(example = "layla.alharbi@example.com") @NotBlank @Email @Size(max = 254) String email,
            @Schema(example = "Layla") @NotBlank @Size(max = 60) String firstName,
            @Schema(example = "Al-Harbi") @NotBlank @Size(max = 60) String lastName,
            @ArraySchema(schema = @Schema(implementation = AssignmentDto.class))
            @NotNull @Size(min = 1, max = 50) List<@Valid @NotNull AssignmentDto> roles) {

        UserService.InviteCommand toCommand() {
            return new UserService.InviteCommand(email.trim(), firstName.trim(), lastName.trim(),
                    AssignmentDto.toAssignments(roles));
        }
    }

    @Schema(name = "UserRolesRequest", description = "The complete set of the user's role assignments")
    record RolesRequest(
            @ArraySchema(schema = @Schema(implementation = AssignmentDto.class))
            @NotNull @Size(max = 50) List<@Valid @NotNull AssignmentDto> roles) {
    }

    @Schema(name = "User", description = "A member of the tenant")
    record UserResponse(
            @Schema(description = "User id (identity-provider subject)", example = "0193a0c0-0000-7000-8000-0000000000aa") UUID userId,
            @Schema(example = "Layla Al-Harbi") String displayName,
            @Schema(example = "ACTIVE") TenantUserStatus status,
            @Schema(description = "Only in single-user responses", example = "layla.alharbi@example.com", nullable = true)
            @Nullable String email,
            @Schema(example = "2026-12-05T09:30:00Z", nullable = true) @Nullable Instant invitedAt,
            @Schema(description = "Last set-up e-mail; empty if sending failed", example = "2026-12-05T09:30:02Z", nullable = true)
            @Nullable Instant inviteSentAt,
            @Schema(description = "First sign-in", example = "2026-12-05T10:02:11Z", nullable = true) @Nullable Instant activatedAt,
            @Schema(example = "2026-12-05T10:02:11Z", nullable = true) @Nullable Instant deactivatedAt,
            @ArraySchema(schema = @Schema(implementation = AssignmentDto.class)) List<AssignmentDto> roles,
            @Schema(example = "1") long version) {

        static UserResponse of(UserService.UserView user) {
            return new UserResponse(user.userId(), user.displayName(), user.status(), user.email(), user.invitedAt(),
                    user.inviteSentAt(), user.activatedAt(), user.deactivatedAt(),
                    user.roles().stream().map(AssignmentDto::of).toList(), user.version());
        }
    }
}
