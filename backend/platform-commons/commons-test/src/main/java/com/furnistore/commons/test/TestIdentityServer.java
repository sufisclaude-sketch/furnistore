package com.furnistore.commons.test;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.springframework.test.context.DynamicPropertyRegistry;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * An in-process stand-in for Keycloak and for tenant-service's {@code /api/v1/me}, for tests:
 * <ul>
 *   <li>OIDC discovery and JWKS under {@link #issuer()}, so services validate real RS256 signatures;</li>
 *   <li>{@link #token()} builds signed access tokens with Keycloak's claim shapes (organization,
 *       realm roles, amr), including broken ones for negative tests;</li>
 *   <li>{@code GET /api/v1/me} answers access snapshots registered with {@link #grant}.</li>
 * </ul>
 * One instance per test JVM: {@link #shared()}.
 */
public final class TestIdentityServer {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static volatile TestIdentityServer shared;

    private final HttpServer server;
    private final RSAKey signingKey;
    private final RSAKey foreignKey;
    private final String baseUrl;
    private final Map<String, Map<String, Object>> snapshots = new ConcurrentHashMap<>();
    private final Map<UUID, String> tenantStatuses = new ConcurrentHashMap<>();
    private volatile boolean snapshotsAvailable = true;

    private TestIdentityServer() throws IOException, JOSEException {
        this.signingKey = new RSAKeyGenerator(2048).keyID("test-key").generate();
        this.foreignKey = new RSAKeyGenerator(2048).keyID("test-key").generate();
        this.server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        this.baseUrl = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/realms/test/.well-known/openid-configuration", this::discovery);
        server.createContext("/realms/test/protocol/openid-connect/certs", this::jwks);
        server.createContext("/api/v1/me", this::me);
        server.start();
    }

    public static TestIdentityServer shared() {
        if (shared == null) {
            synchronized (TestIdentityServer.class) {
                if (shared == null) {
                    try {
                        shared = new TestIdentityServer();
                    } catch (IOException | JOSEException e) {
                        throw new IllegalStateException("Cannot start test identity server", e);
                    }
                }
            }
        }
        return shared;
    }

    public String issuer() {
        return baseUrl + "/realms/test";
    }

    public String baseUrl() {
        return baseUrl;
    }

    /** Points the resource server and the access-snapshot client at this server. */
    public void register(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", this::issuer);
        registry.add("furnistore.security.access-snapshot.url", this::baseUrl);
    }

    /** Registers what {@code /api/v1/me} returns for this user in this tenant. */
    public void grant(UUID tenantId, UUID userId, Set<String> permissions, Set<UUID> branchIds, boolean allBranches) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", tenantId.toString());
        body.put("userId", userId.toString());
        body.put("permissions", List.copyOf(permissions));
        body.put("branchIds", branchIds.stream().map(UUID::toString).toList());
        body.put("allBranches", allBranches);
        body.put("tenantStatus", "ACTIVE");
        body.put("features", List.of());
        snapshots.put(tenantId + ":" + userId, body);
    }

    /** Sets the tenant's status; anything but ACTIVE makes {@code /api/v1/me} answer 403 TENANT_INACTIVE like tenant-service. */
    public void tenantStatus(UUID tenantId, String status) {
        tenantStatuses.put(tenantId, status);
    }

    /** Simulates tenant-service being down (snapshot calls answer 503). */
    public void snapshotsAvailable(boolean available) {
        this.snapshotsAvailable = available;
    }

    public TokenBuilder token() {
        return new TokenBuilder();
    }

    /** Fluent builder for signed access tokens in Keycloak's shape. */
    public final class TokenBuilder {
        private UUID subject = UUID.randomUUID();
        private String username = "test.user";
        private final Map<String, Object> organizations = new LinkedHashMap<>();
        private final List<String> realmRoles = new ArrayList<>();
        private final List<String> amr = new ArrayList<>(List.of("pwd"));
        private Instant expiresAt = Instant.now().plus(Duration.ofMinutes(5));
        private String issuer = TestIdentityServer.this.issuer();
        private boolean foreignSignature;

        public TokenBuilder subject(UUID value) {
            this.subject = value;
            return this;
        }

        public TokenBuilder username(String value) {
            this.username = value;
            return this;
        }

        /** Adds an organization membership with a {@code tenant_id} attribute. */
        public TokenBuilder tenant(String alias, UUID tenantId) {
            organizations.put(alias, Map.of("id", UUID.randomUUID().toString(), "tenant_id", List.of(tenantId.toString())));
            return this;
        }

        /** Adds an organization membership whose organization has no tenant attribute. */
        public TokenBuilder organizationWithoutTenant(String alias) {
            organizations.put(alias, Map.of("id", UUID.randomUUID().toString()));
            return this;
        }

        public TokenBuilder realmRole(String role) {
            realmRoles.add(role);
            return this;
        }

        /** Marks the login as multi-factor (Keycloak {@code amr} contains {@code otp}). */
        public TokenBuilder mfa() {
            amr.add("otp");
            return this;
        }

        public TokenBuilder expiresAt(Instant value) {
            this.expiresAt = value;
            return this;
        }

        public TokenBuilder issuer(String value) {
            this.issuer = value;
            return this;
        }

        /** Signs with a key the server does not publish (signature check must fail). */
        public TokenBuilder signedWithUnknownKey() {
            this.foreignSignature = true;
            return this;
        }

        public UUID subject() {
            return subject;
        }

        public String build() {
            JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                    .issuer(issuer)
                    .subject(subject.toString())
                    .issueTime(Date.from(Instant.now().minusSeconds(5)))
                    .expirationTime(Date.from(expiresAt))
                    .claim("preferred_username", username)
                    .claim("realm_access", Map.of("roles", List.copyOf(realmRoles)))
                    .claim("amr", List.copyOf(amr));
            if (!organizations.isEmpty()) {
                claims.claim("organization", Map.copyOf(organizations));
            }
            try {
                RSAKey key = foreignSignature ? foreignKey : signingKey;
                SignedJWT jwt = new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims.build());
                jwt.sign(new RSASSASigner(key));
                return jwt.serialize();
            } catch (JOSEException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private void discovery(HttpExchange exchange) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("issuer", issuer());
        body.put("jwks_uri", issuer() + "/protocol/openid-connect/certs");
        body.put("authorization_endpoint", issuer() + "/protocol/openid-connect/auth");
        body.put("token_endpoint", issuer() + "/protocol/openid-connect/token");
        body.put("subject_types_supported", List.of("public"));
        body.put("response_types_supported", List.of("code"));
        body.put("id_token_signing_alg_values_supported", List.of("RS256"));
        respond(exchange, 200, JSON.writeValueAsString(body));
    }

    private void jwks(HttpExchange exchange) throws IOException {
        respond(exchange, 200, new JWKSet(signingKey.toPublicJWK()).toString());
    }

    private void me(HttpExchange exchange) throws IOException {
        if (!snapshotsAvailable) {
            respond(exchange, 503, "{}");
            return;
        }
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            respond(exchange, 401, "{}");
            return;
        }
        try {
            JWTClaimsSet claims = SignedJWT.parse(authorization.substring(7)).getJWTClaimsSet();
            String userId = claims.getSubject();
            String tenantId = tenantOf(claims);
            String status = tenantStatuses.getOrDefault(UUID.fromString(tenantId), "ACTIVE");
            if (!"ACTIVE".equals(status)) {
                respond(exchange, 403, "{\"status\":403,\"code\":\"TENANT_INACTIVE\"}");
                return;
            }
            Map<String, Object> body = snapshots.get(tenantId + ":" + userId);
            if (body == null) {
                body = Map.of("tenantId", tenantId, "userId", userId, "permissions", List.of(),
                        "branchIds", List.of(), "allBranches", false, "tenantStatus", "ACTIVE", "features", List.of());
            }
            respond(exchange, 200, JSON.writeValueAsString(body));
        } catch (ParseException | RuntimeException e) {
            respond(exchange, 401, "{}");
        }
    }

    @SuppressWarnings("unchecked")
    private static String tenantOf(JWTClaimsSet claims) throws ParseException {
        Map<String, Object> organizations = claims.getJSONObjectClaim("organization");
        Map<String, Object> organization = (Map<String, Object>) organizations.values().iterator().next();
        return ((List<Object>) organization.get("tenant_id")).getFirst().toString();
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
