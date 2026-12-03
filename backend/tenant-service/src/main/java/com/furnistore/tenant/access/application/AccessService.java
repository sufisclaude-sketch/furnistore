package com.furnistore.tenant.access.application;

import com.furnistore.commons.security.BuiltInRole;
import com.furnistore.commons.security.Permissions;
import com.furnistore.tenant.access.domain.TenantRole;
import com.furnistore.tenant.access.domain.TenantRolePermission;
import com.furnistore.tenant.access.domain.TenantRolePermissionRepository;
import com.furnistore.tenant.access.domain.TenantRoleRepository;
import com.furnistore.tenant.access.domain.TenantUserRole;
import com.furnistore.tenant.access.domain.TenantUserRoleRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Computes a user's access inside the current tenant from role assignments. Always tenant-scoped:
 * Hibernate filters by the current tenant and PostgreSQL Row-Level Security enforces it again.
 */
@Service
public class AccessService {

    private final TenantRoleRepository roles;
    private final TenantRolePermissionRepository rolePermissions;
    private final TenantUserRoleRepository userRoles;

    public AccessService(TenantRoleRepository roles, TenantRolePermissionRepository rolePermissions,
                         TenantUserRoleRepository userRoles) {
        this.roles = roles;
        this.rolePermissions = rolePermissions;
        this.userRoles = userRoles;
    }

    /** One role a user holds, for a branch or (branchId null) for all branches. */
    public record RoleAssignment(String code, String name, @Nullable UUID branchId) {
    }

    /** Effective access of one user in the current tenant. */
    public record AccessView(List<RoleAssignment> roles, Set<String> permissions, Set<UUID> branchIds, boolean allBranches) {
    }

    @Transactional(readOnly = true)
    public AccessView accessOf(UUID userId) {
        List<TenantUserRole> assignments = userRoles.findByUserId(userId);
        if (assignments.isEmpty()) {
            return new AccessView(List.of(), Set.of(), Set.of(), false);
        }
        Set<UUID> roleIds = assignments.stream().map(TenantUserRole::getRoleId).collect(Collectors.toSet());
        Map<UUID, TenantRole> rolesById = roles.findAllById(roleIds).stream()
                .collect(Collectors.toMap(TenantRole::getId, Function.identity()));

        Set<String> permissions = new TreeSet<>(rolePermissions.findPermissionsOfRoles(roleIds));
        permissions.retainAll(Permissions.TENANT);

        Set<UUID> branchIds = new HashSet<>();
        boolean allBranches = false;
        for (TenantUserRole assignment : assignments) {
            if (assignment.getBranchId() == null) {
                allBranches = true;
            } else {
                branchIds.add(assignment.getBranchId());
            }
        }

        List<RoleAssignment> roleAssignments = assignments.stream()
                .filter(assignment -> rolesById.containsKey(assignment.getRoleId()))
                .map(assignment -> {
                    TenantRole role = rolesById.get(assignment.getRoleId());
                    return new RoleAssignment(role.getCode(), role.getName(), assignment.getBranchId());
                })
                .sorted(Comparator.comparing(RoleAssignment::code))
                .toList();
        return new AccessView(roleAssignments, permissions, Set.copyOf(branchIds), allBranches);
    }

    /**
     * Makes sure the current tenant has every built-in role with its default permissions. Used at
     * onboarding (Step 3) and by the local demo seed. Existing roles are left as they are.
     */
    @Transactional
    public void ensureBuiltInRoles() {
        for (BuiltInRole builtIn : BuiltInRole.values()) {
            if (roles.findByCode(builtIn.name()).isPresent()) {
                continue;
            }
            TenantRole role = roles.save(new TenantRole(builtIn.name(), builtIn.displayName(), true));
            builtIn.permissions().stream().sorted()
                    .forEach(permission -> rolePermissions.save(new TenantRolePermission(role.getId(), permission)));
        }
    }

    /** Assigns a role to a user (idempotent). */
    @Transactional
    public void assign(UUID userId, String roleCode, @Nullable UUID branchId) {
        TenantRole role = roles.findByCode(roleCode)
                .orElseThrow(() -> new IllegalArgumentException("Unknown role " + roleCode));
        boolean alreadyAssigned = userRoles.findByUserId(userId).stream()
                .anyMatch(existing -> existing.getRoleId().equals(role.getId())
                        && java.util.Objects.equals(existing.getBranchId(), branchId));
        if (!alreadyAssigned) {
            userRoles.save(new TenantUserRole(userId, role.getId(), branchId));
        }
    }
}
