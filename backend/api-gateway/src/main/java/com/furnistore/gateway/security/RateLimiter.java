package com.furnistore.gateway.security;

import com.furnistore.gateway.GatewayProperties;

import java.time.Duration;

/** Distributed token buckets keyed by caller or tenant. */
public interface RateLimiter {

    /** Takes one token from {@code key}'s bucket; empty when allowed, otherwise the time to wait. */
    Decision tryConsume(String key, GatewayProperties.RateLimit.Limit limit);

    record Decision(boolean allowed, Duration retryAfter) {

        static Decision allow() {
            return new Decision(true, Duration.ZERO);
        }

        static Decision deny(Duration retryAfter) {
            return new Decision(false, retryAfter);
        }
    }
}
