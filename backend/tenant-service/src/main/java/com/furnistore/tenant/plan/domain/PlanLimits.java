package com.furnistore.tenant.plan.domain;

import org.jspecify.annotations.Nullable;

/** Limits of a plan; {@code null} means unlimited. */
public record PlanLimits(@Nullable Integer maxBranches, @Nullable Integer maxUsers, @Nullable Integer maxSkus) {

    public PlanLimits {
        requirePositive(maxBranches, "maxBranches");
        requirePositive(maxUsers, "maxUsers");
        requirePositive(maxSkus, "maxSkus");
    }

    /** True if {@code count} items fit within {@code limit}. */
    public static boolean fits(@Nullable Integer limit, long count) {
        return limit == null || count <= limit;
    }

    private static void requirePositive(@Nullable Integer value, String name) {
        if (value != null && value <= 0) {
            throw new IllegalArgumentException(name + " must be positive or null (unlimited)");
        }
    }
}
