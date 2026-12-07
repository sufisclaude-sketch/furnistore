package com.furnistore.commons.core.error;

/** Error codes shared by all services. Service-specific codes live in each service. */
public enum CommonErrorCode implements ErrorCode {

    VALIDATION_FAILED(400, "Request validation failed"),
    MALFORMED_REQUEST(400, "Malformed request"),
    UNAUTHENTICATED(401, "Authentication required"),
    ACCESS_DENIED(403, "Access denied"),
    TENANT_NOT_SELECTED(403, "No tenant selected"),
    BRANCH_NOT_ALLOWED(403, "Branch not allowed"),
    MFA_REQUIRED(403, "Multi-factor authentication required"),
    TENANT_INACTIVE(403, "Tenant is not active"),
    RESOURCE_NOT_FOUND(404, "Resource not found"),
    METHOD_NOT_ALLOWED(405, "Method not allowed"),
    NOT_ACCEPTABLE(406, "Not acceptable"),
    CONCURRENT_MODIFICATION(409, "Resource was modified by someone else"),
    CONFLICT(409, "Conflict with the current state of the resource"),
    PLAN_LIMIT_REACHED(409, "Subscription plan limit reached"),
    PAYLOAD_TOO_LARGE(413, "Payload too large"),
    UNSUPPORTED_MEDIA_TYPE(415, "Unsupported media type"),
    BUSINESS_RULE_VIOLATION(422, "Business rule violated"),
    CURRENCY_MISMATCH(422, "Currency mismatch"),
    IDEMPOTENCY_KEY_REUSED(422, "Idempotency key reused with a different request"),
    RATE_LIMITED(429, "Too many requests"),
    INTERNAL_ERROR(500, "Internal error"),
    SERVICE_UNAVAILABLE(503, "Service temporarily unavailable");

    private final int httpStatus;
    private final String title;

    CommonErrorCode(int httpStatus, String title) {
        this.httpStatus = httpStatus;
        this.title = title;
    }

    @Override
    public String code() {
        return name();
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }

    @Override
    public String title() {
        return title;
    }
}
