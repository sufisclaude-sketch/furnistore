package com.furnistore.tenant.tenant.domain;

/**
 * Lifecycle of a tenant. Only {@code ACTIVE} tenants can use the platform; every service checks it
 * through the access snapshot.
 * <pre>
 * PROVISIONING ──► ACTIVE ◄──► SUSPENDED
 *      │  ▲
 *      ▼  │ (onboarding repeated)
 *    FAILED
 * </pre>
 * {@code CLOSED} is reserved for off-boarding (later step).
 */
public enum TenantStatus {
    PROVISIONING, FAILED, ACTIVE, SUSPENDED, CLOSED
}
