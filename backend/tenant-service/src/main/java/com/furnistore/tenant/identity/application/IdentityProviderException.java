package com.furnistore.tenant.identity.application;

import com.furnistore.commons.core.error.DomainException;
import com.furnistore.tenant.shared.domain.TenantServiceErrorCode;

/** The identity provider failed; the operation can be repeated (all IdP calls are idempotent). */
public class IdentityProviderException extends DomainException {

    public IdentityProviderException(String operation, Throwable cause) {
        super(TenantServiceErrorCode.IDENTITY_PROVIDER_FAILED,
                "The identity provider could not " + operation + ". Try again in a moment.", cause);
    }
}
