package com.furnistore.commons.security;

import com.furnistore.commons.security.access.AccessSnapshot;
import com.furnistore.commons.security.access.HttpAccessSnapshotProvider;
import com.furnistore.commons.test.TestIdentityServer;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The snapshot cache is per tenant and user, and events can evict one user or a whole tenant. */
class HttpAccessSnapshotProviderTest {

    static final TestIdentityServer IDENTITY = TestIdentityServer.shared();

    // Generous timeouts: the test identity server shares a busy machine with parallel builds, and these
    // tests are about caching, not about timing.
    final HttpAccessSnapshotProvider provider = new HttpAccessSnapshotProvider(
            new FurniStoreSecurityProperties.AccessSnapshot(URI.create(IDENTITY.baseUrl()), Duration.ofHours(1),
                    Duration.ofSeconds(10), Duration.ofSeconds(30)),
            RestClient.builder());

    @Test
    void shouldServeCachedSnapshotsUntilEvicted() {
        UUID tenant = UUID.randomUUID();
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        IDENTITY.grant(tenant, alice, Set.of(Permissions.PRODUCT_READ), Set.of(), true);
        IDENTITY.grant(tenant, bob, Set.of(Permissions.PRODUCT_READ), Set.of(), true);
        assertThat(load(tenant, alice).permissions()).containsExactly(Permissions.PRODUCT_READ);
        assertThat(load(tenant, bob).tenantActive()).isTrue();

        IDENTITY.grant(tenant, alice, Set.of(Permissions.STOCK_READ), Set.of(), true);
        IDENTITY.grant(tenant, bob, Set.of(Permissions.STOCK_READ), Set.of(), true);
        assertThat(load(tenant, alice).permissions()).as("cached").containsExactly(Permissions.PRODUCT_READ);

        provider.evict(tenant, alice);
        assertThat(load(tenant, alice).permissions()).containsExactly(Permissions.STOCK_READ);
        assertThat(load(tenant, bob).permissions()).as("other user still cached").containsExactly(Permissions.PRODUCT_READ);

        provider.evict(tenant, null);
        assertThat(load(tenant, bob).permissions()).containsExactly(Permissions.STOCK_READ);
    }

    @Test
    void shouldTurnTenantServiceRefusalIntoAnInactiveSnapshot() {
        UUID tenant = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        IDENTITY.tenantStatus(tenant, "SUSPENDED");

        AccessSnapshot snapshot = load(tenant, user);

        assertThat(snapshot.tenantActive()).isFalse();
        assertThat(snapshot.permissions()).isEmpty();
    }

    private AccessSnapshot load(UUID tenant, UUID user) {
        String token = IDENTITY.token().subject(user).tenant("t", tenant).build();
        var jwt = NimbusJwtDecoder.withJwkSetUri(IDENTITY.issuer() + "/protocol/openid-connect/certs").build().decode(token);
        return provider.load(IdentityClaims.from(jwt, "tenant_id"), tenant, token);
    }
}
