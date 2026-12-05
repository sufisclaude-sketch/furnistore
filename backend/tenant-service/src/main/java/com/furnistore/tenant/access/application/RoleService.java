package com.furnistore.tenant.access.application;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import com.furnistore.commons.security.BuiltInRole;
import com.furnistore.commons.security.Permissions;
import com.furnistore.commons.security.TenantContext;
import com.furnistore.tenant.access.api.event.AccessChanged;
import com.furnistore.tenant.access.domain.TenantRole;
import com.furnistore.tenant.access.domain.TenantRolePermission;
import com.furnistore.tenant.access.domain.TenantRolePermissionRepository;
import com.furnistore.tenant.access.domain.TenantRoleRepository;
import com.furnistore.tenant.access.domain.TenantUserRole;
import com.furnistore.tenant.access.domain.TenantUserRoleRepository;
import com.furnistore.tenant.branch.application.BranchService;
import com.furnistore.tenant.shared.domain.TenantServiceErrorCode;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Tenant administration of roles and role assignments, with two safety rules on top of the
 * permission checks at the endpoint:
 * <ul>
 *   <li><b>No privilege escalation</b>: callers can only grant, change or remove permissions they hold
 *       themselves, and only for branches in their own scope (tenant-wide only if they are tenant-wide);</li>
 *   <li><b>No lock-out</b>: the tenant always keeps at least one tenant-wide {@code TENANT_ADMIN}.</li>
 * </ul>
 * Every change publishes {@link AccessChanged} so services evict cached permissions.
 */
@Service
public class RoleService {

    static final String TENANT_ADMIN = BuiltInRole.TENANT_ADMIN.name();
    private static final Set<String> BUILT_IN_CODES = Arrays.stream(BuiltInRole.values()).map(Enum::name)
            .collect(Collectors.toUnmodifiableSet());

    private final TenantRoleRepository roles;
    private final TenantRolePermissionRepository rolePermissions;
    private final TenantUserRoleRepository userRoles;
    private final BranchService branches;
    private final ApplicationEventPublisher events;

    public RoleService(TenantRoleRepository roles, TenantRolePermissionRepository rolePermissions,
                       TenantUserRoleRepository userRoles, BranchService branches, ApplicationEventPublisher events) {
        this.roles = roles;
        this.rolePermissions = rolePermissions;
        this.userRoles = userRoles;
        this.branches = branches;
        this.events = events;
    }

    public record RoleView(UUID id, String code, String name, boolean builtIn, Set<String> permissions,
                           long assignedUsers, long version) {
    }

    /** One role held by a user, for one branch or (branchId null) every branch. */
    public record Assignment(String roleCode, @Nullable UUID branchId) {
    }

    @Transactional(readOnly = true)
    public List<RoleView> list() {
        return roles.findAll().stream().sorted(Comparator.comparing(TenantRole::isBuiltIn).reversed()
                .thenComparing(TenantRole::getCode)).map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public RoleView get(UUID id) {
        return view(require(id));
    }

    @Transactional
    public RoleView create(String code, String name, Set<String> permissions) {
        if (BUILT_IN_CODES.contains(code) || roles.findByCode(code).isPresent()) {
            throw new DomainException(TenantServiceErrorCode.DUPLICATE_CODE, "A role with code " + code + " exists");
        }
        validatePermissions(permissions);
        requireCallerHolds(permissions);
        TenantRole role = roles.saveAndFlush(new TenantRole(code, name, false));
        new TreeSet<>(permissions).forEach(permission -> rolePermissions.save(new TenantRolePermission(role.getId(), permission)));
        rolePermissions.flush();
        return view(role);
    }

    @Transactional
    public RoleView update(UUID id, String name, Set<String> permissions, @Nullable Long version) {
        TenantRole role = requireCustom(id);
        if (version != null && version != role.getVersion()) {
            throw new DomainException(CommonErrorCode.CONCURRENT_MODIFICATION,
                    "Someone else changed this role. Reload it and try again.");
        }
        validatePermissions(permissions);
        Set<String> current = permissionsOf(role.getId());
        Set<String> touched = new HashSet<>(current);
        touched.addAll(permissions);
        requireCallerHolds(touched);

        role.rename(name);
        roles.save(role);
        List<TenantRolePermission> existing = rolePermissions.findByRoleId(role.getId());
        existing.stream().filter(p -> !permissions.contains(p.getPermission())).forEach(rolePermissions::delete);
        new TreeSet<>(permissions).stream().filter(p -> !current.contains(p))
                .forEach(p -> rolePermissions.save(new TenantRolePermission(role.getId(), p)));
        rolePermissions.flush();
        roles.flush();
        if (!current.equals(permissions)) {
            events.publishEvent(AccessChanged.of(tenantId(), null, AccessChanged.Reason.ROLE_CHANGED));
        }
        return view(role);
    }

    @Transactional
    public void delete(UUID id) {
        TenantRole role = requireCustom(id);
        if (userRoles.countByRoleId(role.getId()) > 0) {
            throw new DomainException(TenantServiceErrorCode.ROLE_IN_USE, "Remove the role from its users first");
        }
        requireCallerHolds(permissionsOf(role.getId()));
        rolePermissions.deleteAll(rolePermissions.findByRoleId(role.getId()));
        roles.delete(role);
        roles.flush();
    }

    /** Users holding at least one role limited to one of {@code branchIds} (branch-scoped visibility). */
    @Transactional(readOnly = true)
    public Set<UUID> userIdsInBranches(Set<UUID> branchIds) {
        return branchIds.isEmpty() ? Set.of() : Set.copyOf(userRoles.findUserIdsInBranches(branchIds));
    }

    @Transactional(readOnly = true)
    public List<Assignment> assignmentsOf(UUID userId) {
        Map<UUID, TenantRole> byId = rolesById();
        return userRoles.findByUserId(userId).stream()
                .filter(a -> byId.containsKey(a.getRoleId()))
                .map(a -> new Assignment(byId.get(a.getRoleId()).getCode(), a.getBranchId()))
                .sorted(Comparator.comparing(Assignment::roleCode)
                        .thenComparing(a -> a.branchId() == null ? "" : a.branchId().toString()))
                .toList();
    }

    /**
     * Replaces all of a user's role assignments. Both what is removed and what is added must be within
     * the caller's own permissions and branch scope.
     */
    @Transactional
    public List<Assignment> replaceAssignments(UUID userId, Collection<Assignment> wanted) {
        Set<Assignment> target = new LinkedHashSet<>(wanted);
        Map<String, TenantRole> byCode = validate(target);

        List<TenantUserRole> existing = userRoles.findByUserId(userId);
        Map<UUID, TenantRole> byId = rolesById();
        Set<Assignment> current = existing.stream()
                .map(a -> new Assignment(byId.get(a.getRoleId()).getCode(), a.getBranchId()))
                .collect(Collectors.toSet());
        Set<Assignment> added = new HashSet<>(target);
        added.removeAll(current);
        Set<Assignment> removed = new HashSet<>(current);
        removed.removeAll(target);
        for (Assignment change : union(added, removed)) {
            requireCallerHolds(permissionsOf(byCode.get(change.roleCode()).getId()));
            requireCallerCovers(change.branchId());
        }
        boolean losesAdmin = removed.contains(new Assignment(TENANT_ADMIN, null))
                && !target.contains(new Assignment(TENANT_ADMIN, null));
        if (losesAdmin) {
            requireAnotherTenantAdmin(userId);
        }

        existing.stream()
                .filter(a -> removed.contains(new Assignment(byId.get(a.getRoleId()).getCode(), a.getBranchId())))
                .forEach(userRoles::delete);
        added.forEach(a -> userRoles.save(new TenantUserRole(userId, byCode.get(a.roleCode()).getId(), a.branchId())));
        userRoles.flush();
        if (!added.isEmpty() || !removed.isEmpty()) {
            events.publishEvent(AccessChanged.of(tenantId(), userId, AccessChanged.Reason.ROLES_ASSIGNED));
        }
        return assignmentsOf(userId);
    }

    /**
     * Checks, without changing anything, that the caller may give a new user these assignments: the
     * roles exist, the branches are active, and roles and branches are within the caller's own access.
     */
    @Transactional(readOnly = true)
    public void checkAssignable(Collection<Assignment> wanted) {
        Map<String, TenantRole> byCode = validate(new LinkedHashSet<>(wanted));
        for (Assignment assignment : wanted) {
            requireCallerHolds(permissionsOf(byCode.get(assignment.roleCode()).getId()));
            requireCallerCovers(assignment.branchId());
        }
    }

    /** At least one of the roles grants a permission that needs MFA (the user must enrol a second factor). */
    @Transactional(readOnly = true)
    public boolean grantsMfaPermission(Collection<Assignment> assignments) {
        Set<UUID> roleIds = assignments.stream().map(Assignment::roleCode).distinct()
                .map(code -> roles.findByCode(code).map(TenantRole::getId).orElse(null))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        return !roleIds.isEmpty() && rolePermissions.findPermissionsOfRoles(roleIds).stream()
                .anyMatch(Permissions.REQUIRES_MFA::contains);
    }

    /**
     * Removes every role of a user (deactivation). The caller must be able to grant each of them, and
     * the tenant must keep another administrator.
     */
    @Transactional
    public void revokeAll(UUID userId, AccessChanged.Reason reason) {
        List<TenantUserRole> existing = userRoles.findByUserId(userId);
        for (TenantUserRole assignment : existing) {
            requireCallerHolds(permissionsOf(assignment.getRoleId()));
            requireCallerCovers(assignment.getBranchId());
        }
        TenantRole admin = roles.findByCode(TENANT_ADMIN).orElse(null);
        if (admin != null && existing.stream().anyMatch(a -> a.getRoleId().equals(admin.getId()) && a.getBranchId() == null)) {
            requireAnotherTenantAdmin(userId);
        }
        userRoles.deleteAll(existing);
        userRoles.flush();
        events.publishEvent(AccessChanged.of(tenantId(), userId, reason));
    }

    private Map<String, TenantRole> validate(Set<Assignment> target) {
        Map<String, TenantRole> byCode = roles.findAll().stream()
                .collect(Collectors.toMap(TenantRole::getCode, Function.identity()));
        for (Assignment assignment : target) {
            TenantRole role = byCode.get(assignment.roleCode());
            if (role == null) {
                throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "Unknown role " + assignment.roleCode());
            }
            if (TENANT_ADMIN.equals(role.getCode()) && assignment.branchId() != null) {
                throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "TENANT_ADMIN always applies to every branch");
            }
        }
        branches.requireActive(target.stream().map(Assignment::branchId).filter(Objects::nonNull)
                .collect(Collectors.toSet()));
        return byCode;
    }

    private void requireAnotherTenantAdmin(UUID userId) {
        TenantRole admin = roles.findByCode(TENANT_ADMIN).orElseThrow();
        if (userRoles.countOtherTenantWideHolders(admin.getId(), userId) == 0) {
            throw new DomainException(TenantServiceErrorCode.LAST_TENANT_ADMIN,
                    "Make someone else a tenant administrator first");
        }
    }

    private static void validatePermissions(Set<String> permissions) {
        Set<String> unknown = new TreeSet<>(permissions);
        unknown.removeAll(Permissions.TENANT);
        if (!unknown.isEmpty()) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "Not assignable: " + String.join(", ", unknown));
        }
    }

    private static void requireCallerHolds(Collection<String> permissions) {
        if (!TenantContext.require().permissions().containsAll(permissions)) {
            throw new DomainException(CommonErrorCode.ACCESS_DENIED,
                    "You can only grant or change permissions you hold yourself");
        }
    }

    private static void requireCallerCovers(@Nullable UUID branchId) {
        TenantContext caller = TenantContext.require();
        boolean covered = branchId == null ? caller.allBranches() : caller.coversBranch(branchId);
        if (!covered) {
            throw new DomainException(CommonErrorCode.ACCESS_DENIED, "That branch is outside your own branch scope");
        }
    }

    private TenantRole require(UUID id) {
        return roles.findById(id).orElseThrow(() -> new ResourceNotFoundException("Role"));
    }

    private TenantRole requireCustom(UUID id) {
        TenantRole role = require(id);
        if (role.isBuiltIn()) {
            throw new DomainException(TenantServiceErrorCode.BUILT_IN_ROLE_READ_ONLY, "Built-in roles cannot be changed");
        }
        return role;
    }

    private Set<String> permissionsOf(UUID roleId) {
        return rolePermissions.findByRoleId(roleId).stream().map(TenantRolePermission::getPermission)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private Map<UUID, TenantRole> rolesById() {
        return roles.findAll().stream().collect(Collectors.toMap(TenantRole::getId, Function.identity()));
    }

    private RoleView view(TenantRole role) {
        return new RoleView(role.getId(), role.getCode(), role.getName(), role.isBuiltIn(), permissionsOf(role.getId()),
                userRoles.countByRoleId(role.getId()), role.getVersion());
    }

    private static <T> Set<T> union(Set<T> a, Set<T> b) {
        Set<T> all = new HashSet<>(a);
        all.addAll(b);
        return all;
    }

    private static UUID tenantId() {
        return TenantContext.require().tenantId();
    }
}
