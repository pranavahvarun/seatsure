package com.seatsure.ratelimit;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Per-user token bucket stored in Redis. Because the bucket lives in Redis (not in app memory),
 * the limit holds across every app instance.
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    private final StringRedisTemplate redis;
    private final RedisScript<List> script;
    private final int capacity;
    private final double refillPerSecond;
    private final Counter rejected;
    private final Counter redisErrors;

    public RateLimiter(StringRedisTemplate redis, MeterRegistry metrics,
                       @Value("${seatsure.rate-limit.capacity:10}") int capacity,
                       @Value("${seatsure.rate-limit.refill-per-second:5}") double refillPerSecond) {
        this.redis = redis;
        this.script = RedisScript.of(new ClassPathResource("scripts/token_bucket.lua"), List.class);
        this.capacity = capacity;
        this.refillPerSecond = refillPerSecond;
        this.rejected = Counter.builder("seatsure.ratelimit.rejected").register(metrics);
        this.redisErrors = Counter.builder("seatsure.ratelimit.redis.errors").register(metrics);
    }

    /** true = let the request through. Fails OPEN: if Redis is down we allow rather than block everyone. */
    public boolean tryAcquire(String userId, String action) {
        try {
            List<?> res = redis.execute(script, List.of("rl:" + action + ":" + userId),
                    String.valueOf(capacity), String.valueOf(refillPerSecond));
            boolean allowed = res != null && !res.isEmpty() && ((Number) res.get(0)).longValue() == 1L;
            if (!allowed) rejected.increment();
            return allowed;
        } catch (RuntimeException e) {
            redisErrors.increment();
            log.warn("rate limiter unavailable, allowing request: {}", e.getMessage());
            return true;
        }
    }

    /** Seconds until one token is back: used for the Retry-After header. */
    public long retryAfterSeconds() {
        return Math.max(1, (long) Math.ceil(1.0 / refillPerSecond));
    }
}
