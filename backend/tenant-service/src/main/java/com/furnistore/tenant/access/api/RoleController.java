package com.furnistore.tenant.access.api;

import com.furnistore.commons.security.Permissions;
import com.furnistore.commons.web.openapi.ApiAudience;
import com.furnistore.tenant.access.application.RoleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Built-in and custom roles. Built-in roles are read-only; custom roles grant only tenant permissions. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Roles", description = "Roles and the permissions they grant")
@ApiAudience(ApiAudience.Audience.ADMIN)
class RoleController {

    private final RoleService roles;

    RoleController(RoleService roles) {
        this.roles = roles;
    }

    @GetMapping("/permissions")
    @PreAuthorize("@authz.can('role:manage')")
    @Operation(summary = "List assignable permissions", description = "Every permission a tenant role may grant.")
    @ApiResponse(responseCode = "200", description = "Permissions ordered by code")
    List<RoleDtos.PermissionResponse> permissions() {
        return Permissions.TENANT.stream().sorted().map(RoleDtos.PermissionResponse::of).toList();
    }

    @GetMapping("/roles")
    @PreAuthorize("@authz.can('role:manage')")
    @Operation(summary = "List roles", description = "Built-in roles first, then custom roles, by code.")
    @ApiResponse(responseCode = "200", description = "Roles")
    List<RoleDtos.RoleResponse> list() {
        return roles.list().stream().map(RoleDtos.RoleResponse::of).toList();
    }

    @GetMapping("/roles/{roleId}")
    @PreAuthorize("@authz.can('role:manage')")
    @Operation(summary = "Get a role")
    @ApiResponse(responseCode = "200", description = "The role")
    @ApiResponse(responseCode = "404", description = "No such role")
    RoleDtos.RoleResponse get(@PathVariable UUID roleId) {
        return RoleDtos.RoleResponse.of(roles.get(roleId));
    }

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.can('role:manage')")
    @Operation(summary = "Create a custom role", description = "You can only grant permissions you hold yourself. Needs MFA.")
    @ApiResponse(responseCode = "201", description = "Role created")
    @ApiResponse(responseCode = "403", description = "Grants a permission the caller does not hold (ACCESS_DENIED)")
    @ApiResponse(responseCode = "409", description = "Code in use (DUPLICATE_CODE)")
    RoleDtos.RoleResponse create(@Valid @RequestBody RoleDtos.RoleCreateRequest request) {
        return RoleDtos.RoleResponse.of(roles.create(request.code(), request.name(), request.permissions()));
    }

    @PutMapping("/roles/{roleId}")
    @PreAuthorize("@authz.can('role:manage')")
    @Operation(summary = "Update a custom role", description = "Holders' permissions change within seconds (60 s at most).")
    @ApiResponse(responseCode = "200", description = "Role updated")
    @ApiResponse(responseCode = "409", description = "Built-in role (BUILT_IN_ROLE_READ_ONLY) or changed by someone else")
    RoleDtos.RoleResponse update(@PathVariable UUID roleId, @Valid @RequestBody RoleDtos.RoleUpdateRequest request) {
        return RoleDtos.RoleResponse.of(roles.update(roleId, request.name(), request.permissions(), request.version()));
    }

    @DeleteMapping("/roles/{roleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@authz.can('role:manage')")
    @Operation(summary = "Delete a custom role", description = "Only when no user holds it.")
    @ApiResponse(responseCode = "204", description = "Role deleted")
    @ApiResponse(responseCode = "409", description = "Built-in role or still assigned (ROLE_IN_USE)")
    void delete(@PathVariable UUID roleId) {
        roles.delete(roleId);
    }
}
