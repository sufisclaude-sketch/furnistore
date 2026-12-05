package com.furnistore.tenant.user.api;

import com.furnistore.commons.web.api.PageResponse;
import com.furnistore.commons.web.openapi.ApiAudience;
import com.furnistore.tenant.user.application.UserService;
import com.furnistore.tenant.user.domain.TenantUserStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Members of the tenant. Identity (password, MFA) is managed by the identity provider. */
@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Users", description = "Members of the tenant, invitations and role assignments")
@ApiAudience(ApiAudience.Audience.ADMIN)
class UserController {

    private final UserService users;

    UserController(UserService users) {
        this.users = users;
    }

    @GetMapping
    @PreAuthorize("@authz.can('user:read')")
    @Operation(summary = "List users", description = """
            By display name; optionally filtered by status. No e-mail addresses in lists. A caller whose roles \
            cover every branch sees all members; a branch-scoped caller (e.g. a branch manager) sees only \
            members holding a role in one of their branches.""")
    @ApiResponse(responseCode = "200", description = "One page of users")
    PageResponse<UserDtos.UserResponse> list(
            @Parameter(example = "ACTIVE") @RequestParam(required = false) @Nullable TenantUserStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return PageResponse.of(users.list(status, PageRequest.of(page, size, Sort.by("displayName"))),
                UserDtos.UserResponse::of);
    }

    @GetMapping("/{userId}")
    @PreAuthorize("@authz.can('user:read')")
    @Operation(summary = "Get a user", description = """
            Includes the e-mail address from the identity provider. Branch-scoped callers only see members \
            holding a role in one of their branches.""")
    @ApiResponse(responseCode = "200", description = "The user")
    @ApiResponse(responseCode = "404", description = "Not a member of this tenant, or outside the caller's branches")
    UserDtos.UserResponse get(@PathVariable UUID userId) {
        return UserDtos.UserResponse.of(users.get(userId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.can('user:invite')")
    @Operation(summary = "Invite a user", description = """
            Creates the account if the e-mail is new and e-mails a set-up link (set password, verify e-mail, \
            and enrol a second factor when a role needs MFA). A person who already has an account (they work \
            for another company) keeps their password and gets an invitation to join instead; they become a \
            member by accepting it. Either way the user stays INVITED until their first sign-in. You can only \
            give roles and branches within your own access. \
            Counts against the plan's user limit. Needs MFA.""")
    @ApiResponse(responseCode = "201", description = "Invited")
    @ApiResponse(responseCode = "403", description = "A role or branch outside the caller's own access (ACCESS_DENIED)")
    @ApiResponse(responseCode = "409", description = "Already a member (USER_ALREADY_MEMBER) or plan limit reached (PLAN_LIMIT_REACHED)")
    @ApiResponse(responseCode = "502", description = "Identity provider failed (IDENTITY_PROVIDER_FAILED); safe to repeat")
    UserDtos.UserResponse invite(@Valid @RequestBody UserDtos.InviteRequest request) {
        return UserDtos.UserResponse.of(users.invite(request.toCommand()));
    }

    @PostMapping("/{userId}/resend-invite")
    @PreAuthorize("@authz.can('user:invite')")
    @Operation(summary = "Send the set-up e-mail or invitation again", description = """
            Only for invited users. The new link is valid for 72 hours; the previous one stops working.""")
    @ApiResponse(responseCode = "200", description = "E-mail sent")
    @ApiResponse(responseCode = "409", description = "Not invited, or nothing left to set up (INVALID_USER_STATE)")
    UserDtos.UserResponse resendInvite(@PathVariable UUID userId) {
        return UserDtos.UserResponse.of(users.resendInvite(userId));
    }

    @PostMapping("/{userId}/deactivate")
    @PreAuthorize("@authz.can('user:manage')")
    @Operation(summary = "Deactivate a user", description = """
            Revokes all roles, withdraws a pending invitation and removes the user from the tenant, so they \
            can no longer sign in to it. \
            The account itself stays. You cannot deactivate yourself or the last tenant administrator.""")
    @ApiResponse(responseCode = "200", description = "Deactivated")
    @ApiResponse(responseCode = "409", description = "Yourself (INVALID_USER_STATE) or the last administrator (LAST_TENANT_ADMIN)")
    UserDtos.UserResponse deactivate(@PathVariable UUID userId) {
        return UserDtos.UserResponse.of(users.deactivate(userId));
    }

    @PostMapping("/{userId}/reactivate")
    @PreAuthorize("@authz.can('user:manage')")
    @Operation(summary = "Reactivate a user", description = """
            Without roles: assign them again. Someone who never signed in is invited again. Counts against \
            the plan's user limit. Deactivated users are visible to callers whose roles cover every branch.""")
    @ApiResponse(responseCode = "200", description = "Reactivated")
    UserDtos.UserResponse reactivate(@PathVariable UUID userId) {
        return UserDtos.UserResponse.of(users.reactivate(userId));
    }

    @GetMapping("/{userId}/roles")
    @PreAuthorize("@authz.can('role:manage')")
    @Operation(summary = "Get a user's roles")
    @ApiResponse(responseCode = "200", description = "Role assignments")
    List<UserDtos.AssignmentDto> roles(@PathVariable UUID userId) {
        return users.rolesOf(userId).stream().map(UserDtos.AssignmentDto::of).toList();
    }

    @PutMapping("/{userId}/roles")
    @PreAuthorize("@authz.can('role:manage')")
    @Operation(summary = "Replace a user's roles", description = """
            Sets the complete list. Every role and branch added or removed must be within your own access. \
            TENANT_ADMIN always applies to every branch and the tenant keeps at least one. Takes effect in \
            other services within seconds (60 s at most).""")
    @ApiResponse(responseCode = "200", description = "The new role assignments")
    @ApiResponse(responseCode = "409", description = "Would remove the last administrator (LAST_TENANT_ADMIN)")
    List<UserDtos.AssignmentDto> replaceRoles(@PathVariable UUID userId, @Valid @RequestBody UserDtos.RolesRequest request) {
        return users.replaceRoles(userId, UserDtos.AssignmentDto.toAssignments(request.roles())).stream()
                .map(UserDtos.AssignmentDto::of).toList();
    }
}
