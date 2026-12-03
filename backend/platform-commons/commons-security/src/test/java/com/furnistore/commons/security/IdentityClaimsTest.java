package com.furnistore.commons.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdentityClaimsTest {

    private static final UUID USER = UUID.randomUUID();
    private static final UUID TENANT = UUID.randomUUID();

    @Test
    void shouldReadKeycloakOrganizationWithTenantAttribute() {
        IdentityClaims claims = IdentityClaims.from(jwt(Map.of(
                "organization", Map.of("demo-furniture", Map.of("id", "org-1", "tenant_id", List.of(TENANT.toString()))),
                "realm_access", Map.of("roles", List.of("PLATFORM_SUPER_ADMIN", "offline_access")),
                "amr", List.of("pwd", "otp"),
                "preferred_username", "demo.manager")), "tenant_id");

        assertThat(claims.userId()).isEqualTo(USER);
        assertThat(claims.username()).isEqualTo("demo.manager");
        assertThat(claims.organizations()).singleElement().satisfies(org -> {
            assertThat(org.alias()).isEqualTo("demo-furniture");
            assertThat(org.id()).isEqualTo("org-1");
            assertThat(org.tenantId()).isEqualTo(TENANT);
        });
        assertThat(claims.hasRealmRole("PLATFORM_SUPER_ADMIN")).isTrue();
        assertThat(claims.usedAnyOf(List.of("otp"))).isTrue();
        assertThat(claims.usedAnyOf(List.of("hwk"))).isFalse();
    }

    @Test
    void shouldAcceptSingleStringTenantAttribute() {
        IdentityClaims claims = IdentityClaims.from(jwt(Map.of(
                "organization", Map.of("acme", Map.of("tenant_id", TENANT.toString())))), "tenant_id");
        assertThat(claims.organizations().getFirst().tenantId()).isEqualTo(TENANT);
    }

    @Test
    void shouldKeepOrganizationsWithoutUsableTenant() {
        IdentityClaims aliasesOnly = IdentityClaims.from(jwt(Map.of("organization", List.of("acme", "globex"))), "tenant_id");
        IdentityClaims badTenant = IdentityClaims.from(jwt(Map.of(
                "organization", Map.of("acme", Map.of("tenant_id", List.of("not-a-uuid"))))), "tenant_id");

        assertThat(aliasesOnly.organizations()).extracting(IdentityClaims.Organization::tenantId).containsOnlyNulls();
        assertThat(aliasesOnly.organizations()).hasSize(2);
        assertThat(badTenant.organizations().getFirst().tenantId()).isNull();
    }

    @Test
    void shouldHandleMissingOptionalClaims() {
        IdentityClaims claims = IdentityClaims.from(jwt(Map.of("amr", "pwd")), "tenant_id");
        assertThat(claims.organizations()).isEmpty();
        assertThat(claims.realmRoles()).isEmpty();
        assertThat(claims.authenticationMethods()).containsExactly("pwd");
        assertThat(claims.username()).isEqualTo(USER.toString());
    }

    @Test
    void shouldRejectNonUuidSubject() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "RS256").subject("not-a-uuid")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        assertThatThrownBy(() -> IdentityClaims.from(jwt, "tenant_id")).isInstanceOf(IllegalArgumentException.class);
    }

    private static Jwt jwt(Map<String, Object> claims) {
        Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "RS256").subject(USER.toString())
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300));
        claims.forEach(builder::claim);
        return builder.build();
    }
}
