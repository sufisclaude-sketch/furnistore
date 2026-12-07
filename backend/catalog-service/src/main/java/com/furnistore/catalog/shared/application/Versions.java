package com.furnistore.catalog.shared.application;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import org.jspecify.annotations.Nullable;

/** Optimistic locking from the client's side: an update carries the version it read. */
public final class Versions {

    private Versions() {
    }

    /** Fails with 409 {@code CONCURRENT_MODIFICATION} when the caller sent a version that is no longer current. */
    public static void require(long current, @Nullable Long expected) {
        if (expected != null && expected != current) {
            throw new DomainException(CommonErrorCode.CONCURRENT_MODIFICATION,
                    "Someone else changed this record. Reload it and try again.");
        }
    }
}
