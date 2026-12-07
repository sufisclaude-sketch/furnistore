package com.furnistore.commons.security;

import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Who is calling, for which tenant, with which permissions and branch scope.
 *
 * <p>Built from the validated JWT (never from client headers) plus the caller's access snapshot,
 * and bound for the duration of a request with a Java 25 {@link ScopedValue}, so it cannot leak
 * between requests on pooled or virtual threads. Background work binds it explicitly with
 * {@link #runAs} / {@link #callAs}.
 *
 * @param tenantId    the tenant, or {@code null} for a platform administrator acting outside any tenant
 * @param userId      the identity-provider subject
 * @param username    display/login name, for logs and audit
 * @param permissions effective permissions (tenant roles plus platform permissions)
 * @param branchIds   branches the caller may act on when {@code allBranches} is false
 * @param allBranches the caller has at least one role without a branch restriction
 * @param mfa         the token proves a second authentication factor
 * @param branchId    the branch selected for this request ({@code X-Branch-Id}), already validated
 */
public record TenantContext(
        @Nullable UUID tenantId,
        UUID userId,
        String username,
        Set<String> permissions,
        Set<UUID> branchIds,
        boolean allBranches,
        boolean mfa,
        @Nullable UUID branchId) {

    private static final ScopedValue<TenantContext> CURRENT = ScopedValue.newInstance();

    /** The user id of {@link #system} contexts; never a real identity-provider subject. */
    public static final UUID SYSTEM_USER = new UUID(0L, 0L);

    public TenantContext {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(username, "username");
        permissions = Set.copyOf(permissions);
        branchIds = Set.copyOf(branchIds);
    }

    /** The context bound to the current request or task, if any. */
    public static Optional<TenantContext> current() {
        return CURRENT.isBound() ? Optional.of(CURRENT.get()) : Optional.empty();
    }

    /** The current context; it must belong to a tenant. */
    public static TenantContext require() {
        TenantContext context = current().orElseThrow(
                () -> new TenantNotSelectedException("No authenticated tenant context"));
        if (context.tenantId() == null) {
            throw new TenantNotSelectedException("This operation needs a tenant; select one when logging in");
        }
        return context;
    }

    /**
     * The service itself working inside one tenant, e.g. while consuming an event: Row-Level Security
     * applies to that tenant, audit rows record actor {@code SYSTEM}, and it holds no permissions, so
     * it can never pass an {@code @authz} check.
     */
    public static TenantContext system(UUID tenantId, String service) {
        Objects.requireNonNull(tenantId, "tenantId");
        return new TenantContext(tenantId, SYSTEM_USER, "system:" + service, Set.of(), Set.of(), false, false, null);
    }

    /** The current tenant id, if a tenant context is bound. */
    public static Optional<UUID> currentTenantId() {
        return current().map(TenantContext::tenantId);
    }

    public static void runAs(TenantContext context, Runnable task) {
        ScopedValue.where(CURRENT, context).run(task);
    }

    public static <T, X extends Throwable> T callAs(TenantContext context, ScopedValue.CallableOp<T, X> task) throws X {
        return ScopedValue.where(CURRENT, context).call(task);
    }

    /** True for {@link #system} contexts (no person behind the action). */
    public boolean isSystem() {
        return SYSTEM_USER.equals(userId);
    }

    public boolean hasPermission(String permission) {
        return permissions.contains(permission);
    }

    public boolean coversBranch(UUID branch) {
        return allBranches || branchIds.contains(branch);
    }

    public TenantContext withBranch(UUID branch) {
        return new TenantContext(tenantId, userId, username, permissions, branchIds, allBranches, mfa, branch);
    }
}
