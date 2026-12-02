package com.furnistore.commons.core.error;

/**
 * A stable, machine-readable error code. It is returned as the {@code code} member of every
 * RFC 9457 problem response, so clients can translate and react to errors without parsing text.
 *
 * <p>Each service defines its own enum implementing this interface (e.g. {@code INSUFFICIENT_STOCK}).
 * Codes are part of the public API: never rename or reuse one.
 */
public interface ErrorCode {

    /** Upper snake case, unique across the platform, e.g. {@code INSUFFICIENT_STOCK}. */
    String code();

    /** HTTP status the code maps to. */
    int httpStatus();

    /** Short, generic English title. Never contains data from the request. */
    String title();
}
