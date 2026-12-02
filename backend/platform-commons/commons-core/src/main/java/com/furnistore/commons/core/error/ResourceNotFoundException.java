package com.furnistore.commons.core.error;

/**
 * The requested resource does not exist <em>for the caller</em>. Also used when it exists in
 * another tenant, so the response never reveals that it exists (OWASP API1).
 */
public class ResourceNotFoundException extends DomainException {

    public ResourceNotFoundException(String resourceType) {
        super(CommonErrorCode.RESOURCE_NOT_FOUND, resourceType + " not found");
    }
}
