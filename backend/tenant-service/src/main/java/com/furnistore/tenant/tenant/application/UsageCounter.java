package com.furnistore.tenant.tenant.application;

/**
 * Counts how much of a plan limit the current tenant uses. Implemented by the modules that own the
 * counted things (branch, user), so the tenant module enforces limits without depending on them.
 */
public interface UsageCounter {

    Resource resource();

    /** Current usage in the current tenant (call inside a tenant transaction). */
    long count();

    enum Resource {
        BRANCHES, USERS
    }
}
