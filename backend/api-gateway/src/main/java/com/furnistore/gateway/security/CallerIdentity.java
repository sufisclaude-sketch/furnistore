package com.furnistore.gateway.security;

import com.furnistore.commons.security.IdentityClaims;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Optional;
import java.util.UUID;

/**
 * Who is calling the gateway, for rate limiting and logs: the user and (if the login selected one)
 * the tenant. Read from the bearer token (mobile) or from the ID token of the browser session.
 * Authorization itself happens in the services.
 */
public record CallerIdentity(String userId, @Nullable UUID tenantId) {

    static final String TENANT_ATTRIBUTE = "tenant_id";

    public static Optional<CallerIdentity> of(@Nullable Authentication authentication) {
        Jwt token = switch (authentication) {
            case JwtAuthenticationToken bearer -> bearer.getToken();
            case OAuth2AuthenticationToken session when session.getPrincipal() instanceof OidcUser user ->
                    Jwt.withTokenValue(user.getIdToken().getTokenValue())
                            .headers(headers -> headers.put("alg", "RS256"))
                            .claims(claims -> claims.putAll(user.getIdToken().getClaims()))
                            .build();
            case null, default -> null;
        };
        if (token == null) {
            return Optional.empty();
        }
        try {
            IdentityClaims claims = IdentityClaims.from(token, TENANT_ATTRIBUTE);
            UUID tenantId = claims.organizations().size() == 1 ? claims.organizations().getFirst().tenantId() : null;
            return Optional.of(new CallerIdentity(claims.userId().toString(), tenantId));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
