package com.seatsure.support;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.TimeZone;

/**
 * Base class for tests that need the full app + a real database.
 * Before every test the 500 demo seats are reset to AVAILABLE and all holds/bookings are removed,
 * so tests never affect each other.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
public abstract class IntegrationTest {

    static {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    }

    protected static final long EVENT_ID = 1L;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected StringRedisTemplate redis;

    @BeforeEach
    void resetDatabase() {
        jdbc.update("UPDATE seat SET status = 'AVAILABLE', hold_id = NULL, version = 0");
        jdbc.update("DELETE FROM outbox");
        jdbc.update("DELETE FROM booking");
        jdbc.update("DELETE FROM hold");
        redis.execute((RedisCallback<Object>) c -> {                 // clear rate limits + cache
            c.serverCommands().flushAll();
            return null;
        });
    }

    protected int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
