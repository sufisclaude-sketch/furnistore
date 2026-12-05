package com.furnistore.commons.security.web;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.security.FurniStoreSecurityProperties;
import com.furnistore.commons.security.IdentityClaims;
import com.furnistore.commons.security.Permissions;
import com.furnistore.commons.security.TenantContext;
import com.furnistore.commons.security.access.AccessSnapshot;
import com.furnistore.commons.security.access.AccessSnapshotProvider;
import com.furnistore.commons.security.access.AccessSnapshotUnavailableException;
import com.furnistore.commons.web.problem.ProblemResponses;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Runs after JWT authentication: turns the token into a {@link TenantContext} (tenant from the
 * token only, never from a header), loads the caller's permissions, validates {@code X-Branch-Id},
 * and binds the context for the rest of the request. Refusals are RFC 9457 problems.
 */
public class TenantContextFilter extends OncePerRequestFilter {

    public static final String BRANCH_HEADER = "X-Branch-Id";

    private final FurniStoreSecurityProperties properties;
    private final AccessSnapshotProvider accessSnapshots;

    public TenantContextFilter(FurniStoreSecurityProperties properties, AccessSnapshotProvider accessSnapshots) {
        this.properties = properties;
        this.accessSnapshots = accessSnapshots;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
            chain.doFilter(request, response);
            return;
        }

        IdentityClaims identity;
        try {
            identity = IdentityClaims.from(jwtAuthentication.getToken(), properties.tenantAttribute());
        } catch (IllegalArgumentException e) {
            ProblemResponses.write(response, CommonErrorCode.UNAUTHENTICATED,
                    "The access token does not identify a user", request.getRequestURI());
            return;
        }

        TenantContext context;
        try {
            context = buildContext(identity, jwtAuthentication.getToken().getTokenValue(), request, response);
        } catch (AccessSnapshotUnavailableException e) {
            ProblemResponses.write(response, CommonErrorCode.SERVICE_UNAVAILABLE,
                    "Permissions could not be checked right now. Try again shortly.", request.getRequestURI());
            return;
        }
        if (context == null) {
            return; // problem already written
        }

        MDC.put("tenantId", context.tenantId() == null ? "platform" : context.tenantId().toString());
        MDC.put("userId", context.userId().toString());
        try {
            TenantContext.callAs(context, () -> {
                chain.doFilter(request, response);
                return null;
            });
        } catch (IOException | ServletException | RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new ServletException(e);
        } finally {
            MDC.remove("tenantId");
            MDC.remove("userId");
        }
    }

    private TenantContext buildContext(IdentityClaims identity, String token, HttpServletRequest request,
                                       HttpServletResponse response) throws IOException {
        boolean platformAdmin = identity.hasRealmRole(properties.platformAdminRole());
        boolean mfa = identity.usedAnyOf(properties.mfaMethods());
        List<IdentityClaims.Organization> organizations = identity.organizations();

        TenantContext context;
        if (organizations.size() == 1 && organizations.getFirst().tenantId() != null) {
            UUID tenantId = organizations.getFirst().tenantId();
            AccessSnapshot snapshot = accessSnapshots.load(identity, tenantId, token);
            if (!snapshot.tenantActive()) {
                ProblemResponses.write(response, CommonErrorCode.TENANT_INACTIVE,
                        "Your company account is not active. Contact your FurniStore administrator.",
                        request.getRequestURI());
                return null;
            }
            Set<String> permissions = new HashSet<>(snapshot.permissions());
            permissions.retainAll(Permissions.TENANT); // a tenant role can never grant platform permissions
            if (platformAdmin) {
                permissions.addAll(Permissions.PLATFORM);
            }
            context = new TenantContext(tenantId, identity.userId(), identity.username(), permissions,
                    snapshot.branchIds(), snapshot.allBranches(), mfa, null);
        } else if (organizations.isEmpty() && platformAdmin) {
            context = new TenantContext(null, identity.userId(), identity.username(), Permissions.PLATFORM,
                    Set.of(), false, mfa, null);
        } else {
            String detail = organizations.isEmpty()
                    ? "Your account is not a member of any tenant"
                    : organizations.size() > 1
                    ? "The token carries several tenants; sign in to one tenant"
                    : "The tenant of your organization is not configured";
            ProblemResponses.write(response, CommonErrorCode.TENANT_NOT_SELECTED, detail, request.getRequestURI());
            return null;
        }

        String branchHeader = request.getHeader(BRANCH_HEADER);
        if (branchHeader == null || branchHeader.isBlank()) {
            return context;
        }
        UUID branchId;
        try {
            branchId = UUID.fromString(branchHeader.trim());
        } catch (IllegalArgumentException e) {
            ProblemResponses.write(response, CommonErrorCode.MALFORMED_REQUEST,
                    BRANCH_HEADER + " must be a UUID", request.getRequestURI());
            return null;
        }
        if (context.tenantId() == null || !context.coversBranch(branchId)) {
            ProblemResponses.write(response, CommonErrorCode.BRANCH_NOT_ALLOWED,
                    "You are not assigned to this branch", request.getRequestURI());
            return null;
        }
        return context.withBranch(branchId);
    }
}
