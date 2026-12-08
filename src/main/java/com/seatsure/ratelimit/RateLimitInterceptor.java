package com.seatsure.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Instant;

/** Runs before the hold/confirm controllers: too many requests from one user -> 429. */
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimiter limiter;
    private final boolean enabled;

    public RateLimitInterceptor(RateLimiter limiter, @Value("${seatsure.rate-limit.enabled:true}") boolean enabled) {
        this.limiter = limiter;
        this.enabled = enabled;
    }

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws Exception {
        if (!enabled || !"POST".equals(req.getMethod())) return true;
        String user = req.getHeader("X-User-Id");
        if (user == null || user.isBlank()) return true;          // the controller will answer 400

        String action = req.getRequestURI().endsWith("/confirm") ? "confirm" : "hold";
        if (limiter.tryAcquire(user, action)) return true;

        res.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        res.setHeader("Retry-After", String.valueOf(limiter.retryAfterSeconds()));
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.getWriter().write("""
                {"status":429,"error":"Too Many Requests","message":"slow down: too many requests, retry shortly","path":"%s","timestamp":"%s"}"""
                .formatted(req.getRequestURI(), Instant.now()));
        return false;                                               // stop here; controller never runs
    }
}
