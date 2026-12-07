package com.furnistore.commons.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * {@code furnistore.security.*}.
 *
 * @param tenantAttribute   organization attribute in the token that holds the tenant id
 * @param mfaMethods        {@code amr} values that count as a second factor
 * @param platformAdminRole realm role of the SaaS owner
 * @param accessSnapshot    where and how long to cache the caller's permissions
 */
@ConfigurationProperties("furnistore.security")
public record FurniStoreSecurityProperties(
        @DefaultValue("tenant_id") String tenantAttribute,
        @DefaultValue({"otp", "totp", "hwk", "swk", "mfa", "webauthn"}) List<String> mfaMethods,
        @DefaultValue("PLATFORM_SUPER_ADMIN") String platformAdminRole,
        @DefaultValue AccessSnapshot accessSnapshot) {

    /**
     * @param url      tenant-service base URL; the snapshot is {@code GET {url}/api/v1/me}
     * @param cacheTtl how long a snapshot is reused (role changes apply within this time)
     * @param connectTimeout how long to wait for a connection to tenant-service (a stopped service fails
     *                       fast)
     * @param readTimeout    how long to wait for the answer: long enough for the first lookup after
     *                       tenant-service starts (cold caches, signing keys fetched from Keycloak)
     */
    public record AccessSnapshot(
            @DefaultValue("http://localhost:8081") URI url,
            @DefaultValue("60s") Duration cacheTtl,
            @DefaultValue("2s") Duration connectTimeout,
            @DefaultValue("5s") Duration readTimeout) {
    }
}
