package com.furnistore.gateway.security;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.web.problem.ProblemResponses;
import com.furnistore.gateway.GatewayProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/**
 * Per-user and per-tenant limits on {@code /api/**} (CLAUDE.md security rule 9). Runs after
 * authentication; answers 429 problem+json with {@code Retry-After}.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimiter limiter;
    private final GatewayProperties.RateLimit limits;

    public RateLimitFilter(RateLimiter limiter, GatewayProperties.RateLimit limits) {
        this.limiter = limiter;
        this.limits = limits;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !limits.enabled() || !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Optional<CallerIdentity> caller = CallerIdentity.of(SecurityContextHolder.getContext().getAuthentication());
        if (caller.isPresent()) {
            RateLimiter.Decision user = limiter.tryConsume("user:" + caller.get().userId(), limits.perUser());
            if (!user.allowed()) {
                reject(request, response, user);
                return;
            }
            if (caller.get().tenantId() != null) {
                RateLimiter.Decision tenant = limiter.tryConsume("tenant:" + caller.get().tenantId(), limits.perTenant());
                if (!tenant.allowed()) {
                    reject(request, response, tenant);
                    return;
                }
            }
        }
        chain.doFilter(request, response);
    }

    private static void reject(HttpServletRequest request, HttpServletResponse response, RateLimiter.Decision decision)
            throws IOException {
        long seconds = Math.max(1, (decision.retryAfter().toMillis() + 999) / 1000);
        response.setHeader("Retry-After", Long.toString(seconds));
        ProblemResponses.write(response, CommonErrorCode.RATE_LIMITED,
                "Too many requests. Try again in " + seconds + " seconds.", request.getRequestURI());
    }
}
