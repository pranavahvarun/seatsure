package com.seatsure.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seatsure.event.EventDtos.SeatMapResponse;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Cache-aside for the seat map: try Redis first, otherwise build it from Postgres and store it
 * for a short TTL. When 10,000 people refresh the seat map, Postgres answers about once a second.
 *
 * Staleness is safe: the map is only for display. Holding a seat always goes through the atomic
 * UPDATE in Postgres, so a stale "AVAILABLE" can never cause an oversell, just a polite 409.
 */
@Component
public class SeatMapCache {

    private static final Logger log = LoggerFactory.getLogger(SeatMapCache.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final Duration ttl;
    private final Counter hits;
    private final Counter misses;

    public SeatMapCache(StringRedisTemplate redis, ObjectMapper json, MeterRegistry metrics,
                        @Value("${seatsure.seat-map.cache-ttl:1s}") Duration ttl) {
        this.redis = redis;
        this.json = json;
        this.ttl = ttl;
        this.hits = Counter.builder("seatsure.seatmap.cache").tag("result", "hit").register(metrics);
        this.misses = Counter.builder("seatsure.seatmap.cache").tag("result", "miss").register(metrics);
    }

    public SeatMapResponse getOrLoad(long eventId, Supplier<SeatMapResponse> loader) {
        String key = "seatmap:" + eventId;
        Optional<SeatMapResponse> cached = read(key);
        if (cached.isPresent()) {
            hits.increment();
            return cached.get();
        }
        misses.increment();
        SeatMapResponse fresh = loader.get();
        write(key, fresh);
        return fresh;
    }

    // Redis problems are logged and ignored: the app falls back to Postgres instead of failing.
    private Optional<SeatMapResponse> read(String key) {
        try {
            String raw = redis.opsForValue().get(key);
            return raw == null ? Optional.empty() : Optional.of(json.readValue(raw, SeatMapResponse.class));
        } catch (Exception e) {
            log.warn("seat-map cache read failed, using database: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private void write(String key, SeatMapResponse value) {
        try {
            redis.opsForValue().set(key, json.writeValueAsString(value), ttl);
        } catch (Exception e) {
            log.warn("seat-map cache write failed: {}", e.getMessage());
        }
    }
}
