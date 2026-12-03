package com.furnistore.commons.security;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;

/** The request has no (single) tenant: token without organization, or with several. */
public class TenantNotSelectedException extends DomainException {

    public TenantNotSelectedException(String detail) {
        super(CommonErrorCode.TENANT_NOT_SELECTED, detail);
    }
}
