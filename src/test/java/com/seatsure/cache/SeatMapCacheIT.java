package com.seatsure.cache;

import com.seatsure.event.EventDtos.SeatMapResponse;
import com.seatsure.event.EventService;
import com.seatsure.support.IntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class SeatMapCacheIT extends IntegrationTest {

    @Autowired EventService events;
    @Autowired MeterRegistry metrics;

    private double misses() {
        var c = metrics.find("seatsure.seatmap.cache").tag("result", "miss").counter();
        return c == null ? 0 : c.count();
    }

    @Test
    @DisplayName("Seat map is served from Redis for up to 1 s, then refreshed from Postgres")
    void cachedThenRefreshed() {
        assertThat(events.getSeatMap(EVENT_ID).available()).isEqualTo(500);      // miss -> stored

        jdbc.update("UPDATE seat SET status = 'BOOKED' WHERE id = 1");          // change DB behind the cache
        assertThat(events.getSeatMap(EVENT_ID).available()).isEqualTo(500);      // hit -> still the cached copy

        await().atMost(Duration.ofSeconds(3)).untilAsserted(() ->
                assertThat(events.getSeatMap(EVENT_ID).available()).isEqualTo(499)); // TTL passed -> fresh
    }

    @Test
    @DisplayName("1,000 seat-map reads hit Postgres only a handful of times")
    void cacheAbsorbsLoad() {
        double before = misses();
        long start = System.nanoTime();
        for (int i = 0; i < 1000; i++) events.getSeatMap(EVENT_ID);
        double seconds = (System.nanoTime() - start) / 1e9;
        double dbLoads = misses() - before;

        // about one Postgres load per second of test time; everything else came from Redis
        assertThat(dbLoads).isLessThanOrEqualTo(Math.ceil(seconds) + 1);
        System.out.printf("[proof] seat map: 1,000 reads in %.1f s -> only %.0f Postgres queries, rest from Redis%n",
                seconds, dbLoads);
    }
}
