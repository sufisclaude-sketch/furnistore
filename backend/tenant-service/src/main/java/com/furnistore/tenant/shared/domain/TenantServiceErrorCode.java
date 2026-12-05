package com.furnistore.tenant.shared.domain;

import com.furnistore.commons.core.error.ErrorCode;

/** Error codes of tenant-service (stable API: never rename or reuse). */
public enum TenantServiceErrorCode implements ErrorCode {

    TENANT_ALIAS_TAKEN(409, "Tenant alias already in use"),
    INVALID_TENANT_STATE(409, "Not allowed in the tenant's current state"),
    DUPLICATE_CODE(409, "Code already in use"),
    BUILT_IN_ROLE_READ_ONLY(409, "Built-in roles cannot be changed"),
    ROLE_IN_USE(409, "Role is still assigned to users"),
    LAST_TENANT_ADMIN(409, "The tenant must keep at least one administrator"),
    USER_ALREADY_MEMBER(409, "User is already a member of this tenant"),
    INVALID_USER_STATE(409, "Not allowed in the user's current state"),
    IDENTITY_PROVIDER_FAILED(502, "The identity provider could not complete the request"),
    ONBOARDING_INCOMPLETE(502, "Onboarding could not be completed");

    private final int httpStatus;
    private final String title;

    TenantServiceErrorCode(int httpStatus, String title) {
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
