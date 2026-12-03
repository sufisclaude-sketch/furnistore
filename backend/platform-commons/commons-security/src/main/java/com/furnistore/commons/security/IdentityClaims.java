package com.furnistore.commons.security;

import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The parts of an access token FurniStore relies on, read from standard OIDC claims plus the
 * Keycloak {@code organization} claim. Everything identity-provider specific is in this class.
 *
 * <p>Expected organization claim (membership mapper with "add id" and "add attributes" on):
 * <pre>{"organization": {"demo-furniture": {"id": "...", "tenant_id": ["0193..."]}}}</pre>
 */
public record IdentityClaims(
        UUID userId,
        String username,
        List<Organization> organizations,
        Set<String> realmRoles,
        Set<String> authenticationMethods) {

    /** One organization (tenant membership) from the token. */
    public record Organization(String alias, @Nullable String id, @Nullable UUID tenantId) {
    }

    public static IdentityClaims from(Jwt jwt, String tenantAttribute) {
        UUID userId = UUID.fromString(jwt.getSubject());
        String username = firstNonBlank(jwt.getClaimAsString("preferred_username"), jwt.getSubject());
        return new IdentityClaims(
                userId,
                username,
                organizations(jwt.getClaims().get("organization"), tenantAttribute),
                realmRoles(jwt.getClaims().get("realm_access")),
                stringSet(jwt.getClaims().get("amr")));
    }

    public boolean hasRealmRole(String role) {
        return realmRoles.contains(role);
    }

    /** True when the token's {@code amr} contains any of the given second-factor methods. */
    public boolean usedAnyOf(Collection<String> mfaMethods) {
        return authenticationMethods.stream().anyMatch(mfaMethods::contains);
    }

    private static List<Organization> organizations(@Nullable Object claim, String tenantAttribute) {
        List<Organization> result = new ArrayList<>();
        if (claim instanceof Map<?, ?> byAlias) {
            for (var entry : byAlias.entrySet()) {
                String alias = String.valueOf(entry.getKey());
                if (entry.getValue() instanceof Map<?, ?> details) {
                    result.add(new Organization(alias, asString(details.get("id")),
                            asUuid(firstValue(details.get(tenantAttribute)))));
                } else {
                    result.add(new Organization(alias, null, null));
                }
            }
        } else if (claim instanceof Collection<?> aliases) {
            aliases.forEach(alias -> result.add(new Organization(String.valueOf(alias), null, null)));
        }
        return List.copyOf(result);
    }

    private static Set<String> realmRoles(@Nullable Object realmAccess) {
        if (realmAccess instanceof Map<?, ?> map) {
            return stringSet(map.get("roles"));
        }
        return Set.of();
    }

    private static Set<String> stringSet(@Nullable Object value) {
        if (value instanceof Collection<?> values) {
            Set<String> result = new HashSet<>();
            values.forEach(v -> result.add(String.valueOf(v)));
            return Set.copyOf(result);
        }
        if (value instanceof String single && !single.isBlank()) {
            return Set.of(single);
        }
        return Set.of();
    }

    private static @Nullable Object firstValue(@Nullable Object value) {
        if (value instanceof Collection<?> values) {
            return values.isEmpty() ? null : values.iterator().next();
        }
        return value;
    }

    private static @Nullable String asString(@Nullable Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static @Nullable UUID asUuid(@Nullable Object value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(String.valueOf(value));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String firstNonBlank(@Nullable String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }
}
