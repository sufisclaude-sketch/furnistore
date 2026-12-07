package com.furnistore.commons.security.access;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.security.FurniStoreSecurityProperties;
import com.furnistore.commons.security.IdentityClaims;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.util.Set;
import java.util.UUID;

/**
 * Asks tenant-service for the caller's permissions ({@code GET /api/v1/me}) with the caller's own
 * token, so tenant-service applies the same tenant isolation. Results are cached per tenant and user
 * for {@code furnistore.security.access-snapshot.cache-ttl}.
 */
public class HttpAccessSnapshotProvider implements AccessSnapshotProvider, AccessSnapshotEvictor {

    private static final Logger log = LoggerFactory.getLogger(HttpAccessSnapshotProvider.class);

    private final RestClient client;
    private final Cache<Key, AccessSnapshot> cache;

    private record Key(UUID tenantId, UUID userId) {
    }

    public HttpAccessSnapshotProvider(FurniStoreSecurityProperties.AccessSnapshot settings, RestClient.Builder builder) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(settings.connectTimeout()).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(settings.readTimeout());
        this.client = builder.clone()
                .baseUrl(settings.url().toString())
                .requestFactory(requestFactory)
                .build();
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(settings.cacheTtl())
                .maximumSize(20_000)
                .build();
    }

    @Override
    public AccessSnapshot load(IdentityClaims identity, UUID tenantId, String bearerToken) {
        return cache.get(new Key(tenantId, identity.userId()), key -> fetch(key, bearerToken));
    }

    private AccessSnapshot fetch(Key key, String bearerToken) {
        AccessSnapshot snapshot;
        try {
            snapshot = client.get()
                    .uri("/api/v1/me")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(AccessSnapshot.class);
        } catch (HttpClientErrorException.Forbidden e) {
            if (e.getResponseBodyAsString().contains(CommonErrorCode.TENANT_INACTIVE.code())) {
                // tenant-service refuses suspended or closed tenants: pass the refusal on as 403, not 503.
                return new AccessSnapshot(key.tenantId(), key.userId(), Set.of(), Set.of(), false, "INACTIVE", Set.of());
            }
            log.warn("Access snapshot lookup refused for tenant {}: {}", key.tenantId(), e.getMessage());
            throw new AccessSnapshotUnavailableException("Permission service refused the lookup", e);
        } catch (RestClientException e) {
            log.warn("Access snapshot lookup failed for tenant {}: {}", key.tenantId(), e.getMessage());
            throw new AccessSnapshotUnavailableException("Permission service unavailable", e);
        }
        if (snapshot == null || !key.tenantId().equals(snapshot.tenantId()) || !key.userId().equals(snapshot.userId())) {
            throw new AccessSnapshotUnavailableException("Permission service returned a snapshot for another caller");
        }
        return snapshot;
    }

    @Override
    public void evict(UUID tenantId, @Nullable UUID userId) {
        if (userId != null) {
            cache.invalidate(new Key(tenantId, userId));
        } else {
            cache.asMap().keySet().removeIf(key -> key.tenantId().equals(tenantId));
        }
    }

    /** Drops every cached snapshot. */
    public void evictAll() {
        cache.invalidateAll();
    }
}
