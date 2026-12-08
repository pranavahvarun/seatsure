package com.seatsure.ratelimit;

import com.seatsure.support.IntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Token bucket: capacity 10, refill 1/s in tests. */
class RateLimitIT extends IntegrationTest {

    @Autowired TestRestTemplate http;

    private HttpStatusCode hold(String user) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-User-Id", user);
        // seat 9999 doesn't exist -> 404 when allowed, so the test changes no seats
        return http.exchange("/events/1/holds", HttpMethod.POST,
                new HttpEntity<>("{\"seatIds\":[9999]}", h), String.class).getStatusCode();
    }

    @Test
    @DisplayName("A user firing 20 requests in a burst gets ~10 through, the rest 429 with Retry-After")
    void burstIsLimited() {
        List<HttpStatusCode> codes = new ArrayList<>();
        for (int i = 0; i < 20; i++) codes.add(hold("spammer"));

        long limited = codes.stream().filter(c -> c.value() == 429).count();
        long passed = codes.size() - limited;

        assertThat(passed).isBetween(10L, 12L);          // 10 burst + maybe 1-2 refilled during the loop
        assertThat(limited).isGreaterThanOrEqualTo(8);
        System.out.printf("[proof] rate limit: 20 burst requests -> %d allowed, %d rejected with 429%n", passed, limited);
    }

    @Test
    @DisplayName("Limits are per user: one spammer does not block anyone else")
    void limitsArePerUser() {
        for (int i = 0; i < 15; i++) hold("spammer");
        assertThat(hold("normal-user").value()).isEqualTo(404);   // allowed (404 = seat doesn't exist)
    }

    @Test
    @DisplayName("429 responses carry a Retry-After header")
    void retryAfterHeader() {
        for (int i = 0; i < 12; i++) hold("impatient");
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-User-Id", "impatient");
        ResponseEntity<String> r = http.exchange("/events/1/holds", HttpMethod.POST,
                new HttpEntity<>("{\"seatIds\":[9999]}", h), String.class);
        assertThat(r.getStatusCode().value()).isEqualTo(429);
        assertThat(r.getHeaders().getFirst("Retry-After")).isNotBlank();
    }
}
