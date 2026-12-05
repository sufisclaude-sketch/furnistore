package com.furnistore.commons.security;

import java.util.UUID;

/**
 * Permission checks for {@code @PreAuthorize}, registered as bean {@code authz}:
 * <pre>
 * &#64;PreAuthorize("@authz.can('product:write')")
 * &#64;PreAuthorize("@authz.canInBranch('stock:adjust', #branchId)")
 * </pre>
 * Checks permissions only, never role names (CLAUDE.md rule 4). Administrative permissions also
 * need MFA evidence in the token, otherwise {@link MfaRequiredException} (403 {@code MFA_REQUIRED}).
 */
public class Authz {

    /** The caller holds {@code permission}. */
    public boolean can(String permission) {
        return TenantContext.current().map(context -> holds(context, permission)).orElse(false);
    }

    /** The caller belongs to a tenant (any member, whatever their permissions). */
    public boolean member() {
        return TenantContext.current().map(context -> context.tenantId() != null).orElse(false);
    }

    /** The caller holds {@code permission} for every branch of the tenant (not branch-limited). */
    public boolean canInAllBranches(String permission) {
        return TenantContext.current().map(context -> context.allBranches() && holds(context, permission)).orElse(false);
    }

    /** The caller holds {@code permission} and the branch is in their scope. */
    public boolean canInBranch(String permission, UUID branchId) {
        return TenantContext.current()
                .map(context -> holds(context, permission) && branchId != null && context.coversBranch(branchId))
                .orElse(false);
    }

    /** The caller holds {@code permission} for the branch selected with {@code X-Branch-Id}. */
    public boolean canInSelectedBranch(String permission) {
        return TenantContext.current()
                .map(context -> context.branchId() != null && holds(context, permission)
                        && context.coversBranch(context.branchId()))
                .orElse(false);
    }

    private static boolean holds(TenantContext context, String permission) {
        if (!context.hasPermission(permission)) {
            return false;
        }
        if (Permissions.requiresMfa(permission) && !context.mfa()) {
            throw new MfaRequiredException(permission);
        }
        return true;
    }
}
