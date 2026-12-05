package com.furnistore.tenant.shared.application;

import com.furnistore.commons.security.TenantContext;

import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Runs work inside one tenant on behalf of the current caller, typically a platform administrator
 * (whose own context has no tenant). Data access then goes through the tenant's Row-Level Security
 * like any tenant request, and audit rows name the platform administrator as the actor.
 *
 * <p>The work must open its own transaction (call a {@code @Transactional} bean): Hibernate takes the
 * tenant when the session starts.
 */
public final class TenantScopes {

    private TenantScopes() {
    }

    public static <T> T callIn(UUID tenantId, Supplier<T> work) {
        TenantContext caller = TenantContext.current()
                .orElseThrow(() -> new IllegalStateException("No caller context to act for"));
        TenantContext scope = new TenantContext(tenantId, caller.userId(), caller.username(), Set.of(), Set.of(),
                true, caller.mfa(), null);
        return TenantContext.callAs(scope, work::get);
    }

    public static void runIn(UUID tenantId, Runnable work) {
        callIn(tenantId, () -> {
            work.run();
            return null;
        });
    }
}
