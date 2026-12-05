package com.furnistore.tenant.user.domain;

/** Membership of a user in a tenant. INVITED until the first sign-in into the tenant. */
public enum TenantUserStatus {
    INVITED, ACTIVE, DEACTIVATED
}
