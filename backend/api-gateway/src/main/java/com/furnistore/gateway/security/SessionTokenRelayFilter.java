package com.furnistore.gateway.security;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.web.problem.ProblemResponses;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * BFF token relay (architecture §7.1): for an API request from a signed-in browser session, puts the
 * session's access token (refreshed when needed) into {@code Authorization: Bearer} for the
 * downstream service, and removes browser-only headers (session cookie, CSRF token) so they never
 * leave the gateway. The browser itself never sees the token.
 */
public class SessionTokenRelayFilter extends OncePerRequestFilter {

    static final Set<String> STRIPPED = Set.of("cookie", "x-xsrf-token", "authorization");

    private final OAuth2AuthorizedClientManager authorizedClients;

    public SessionTokenRelayFilter(OAuth2AuthorizedClientManager authorizedClients) {
        this.authorizedClients = authorizedClients;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof OAuth2AuthenticationToken session)) {
            chain.doFilter(request, response);
            return;
        }
        OAuth2AuthorizedClient client;
        try {
            client = authorizedClients.authorize(OAuth2AuthorizeRequest
                    .withClientRegistrationId(session.getAuthorizedClientRegistrationId())
                    .principal(session)
                    .attribute(HttpServletRequest.class.getName(), request)
                    .attribute(HttpServletResponse.class.getName(), response)
                    .build());
        } catch (OAuth2AuthorizationException e) {
            client = null;
        }
        if (client == null || client.getAccessToken() == null) {
            request.getSession().invalidate();
            ProblemResponses.write(response, CommonErrorCode.UNAUTHENTICATED,
                    "Your session has ended. Sign in again.", request.getRequestURI());
            return;
        }
        chain.doFilter(new RelayedRequest(request, client.getAccessToken().getTokenValue()), response);
    }

    /** The original request with a bearer token instead of browser credentials. */
    static final class RelayedRequest extends HttpServletRequestWrapper {

        private final String authorization;

        RelayedRequest(HttpServletRequest request, String accessToken) {
            super(request);
            this.authorization = "Bearer " + accessToken;
        }

        @Override
        public String getHeader(String name) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.equals("authorization")) {
                return authorization;
            }
            return STRIPPED.contains(lower) ? null : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.equals("authorization")) {
                return Collections.enumeration(List.of(authorization));
            }
            return STRIPPED.contains(lower) ? Collections.emptyEnumeration() : super.getHeaders(name);
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            List<String> names = new ArrayList<>();
            for (String name : Collections.list(super.getHeaderNames())) {
                if (!STRIPPED.contains(name.toLowerCase(Locale.ROOT))) {
                    names.add(name);
                }
            }
            names.add(HttpHeaders.AUTHORIZATION);
            return Collections.enumeration(names);
        }
    }
}
