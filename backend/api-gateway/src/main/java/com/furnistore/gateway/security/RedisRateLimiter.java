package com.furnistore.gateway.security;

import com.furnistore.gateway.GatewayProperties;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.Bucket4jLettuce;
import io.lettuce.core.RedisClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Bucket4j buckets in Redis (compare-and-swap, works on Redis OSS 7.2 and ElastiCache, ADR-0009),
 * so the limit holds across gateway instances. If Redis is unreachable the request is allowed and
 * a warning is logged: rate limiting protects capacity, it is not an access control.
 */
public class RedisRateLimiter implements RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);
    private static final String PREFIX = "furnistore:ratelimit:";

    private final ProxyManager<byte[]> buckets;

    public RedisRateLimiter(RedisClient redisClient, Duration longestPeriod) {
        this.buckets = Bucket4jLettuce.casBasedBuilder(redisClient)
                .expirationAfterWrite(ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(longestPeriod))
                .build();
    }

    @Override
    public Decision tryConsume(String key, GatewayProperties.RateLimit.Limit limit) {
        BucketConfiguration configuration = BucketConfiguration.builder()
                .addLimit(bandwidth -> bandwidth.capacity(limit.capacity()).refillGreedy(limit.capacity(), limit.period()))
                .build();
        try {
            ConsumptionProbe probe = buckets.builder()
                    .build((PREFIX + key).getBytes(StandardCharsets.UTF_8), () -> configuration)
                    .tryConsumeAndReturnRemaining(1);
            return probe.isConsumed()
                    ? Decision.allow()
                    : Decision.deny(Duration.ofNanos(probe.getNanosToWaitForRefill()));
        } catch (RuntimeException e) {
            log.warn("Rate limiter unavailable, allowing request: {}", e.getMessage());
            return Decision.allow();
        }
    }
}
