package com.furnistore.commons.core.error;

import java.time.Duration;
import java.util.Objects;

/**
 * A temporary condition the caller can wait out, e.g. data another service has not delivered yet.
 * The response carries {@code Retry-After}.
 */
public class RetryLaterException extends DomainException {

    private final Duration retryAfter;

    public RetryLaterException(ErrorCode errorCode, String detail, Duration retryAfter) {
        super(errorCode, detail);
        this.retryAfter = Objects.requireNonNull(retryAfter, "retryAfter");
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
