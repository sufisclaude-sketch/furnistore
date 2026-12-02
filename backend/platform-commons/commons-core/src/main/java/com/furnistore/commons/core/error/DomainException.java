package com.furnistore.commons.core.error;

import java.util.Objects;

/**
 * Base class for expected, business-level failures. The web layer turns it into an RFC 9457
 * problem response with the exception's {@link ErrorCode}.
 *
 * <p>The {@code detail} text is shown to the caller, so it must never contain data from another
 * tenant, internal identifiers, SQL or stack information.
 */
public class DomainException extends RuntimeException {

    private final transient ErrorCode errorCode;

    public DomainException(ErrorCode errorCode, String detail) {
        super(detail);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
    }

    public DomainException(ErrorCode errorCode, String detail, Throwable cause) {
        super(detail, cause);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    /** Text safe to show to the caller. */
    public String detail() {
        return getMessage();
    }
}
