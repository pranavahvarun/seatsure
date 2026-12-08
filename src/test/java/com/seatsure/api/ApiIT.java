package com.seatsure.api;

import com.seatsure.support.IntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** End-to-end over real HTTP: status codes and headers the API promises. */
class ApiIT extends IntegrationTest {

    @Autowired
    TestRestTemplate http;

    private HttpHeaders headers(String user) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        if (user != null) h.set("X-User-Id", user);
        return h;
    }

    @Test
    @DisplayName("Seat map lists all 500 seats; unknown event is 404")
    void seatMap() {
        ResponseEntity<Map> ok = http.getForEntity("/events/1/seats", Map.class);
        assertThat(ok.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ok.getBody()).containsEntry("total", 500).containsEntry("available", 500);

        assertThat(http.getForEntity("/events/99/seats", Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("Full flow: hold 201 -> taken seat 409 -> confirm 201 -> retry 200 replay")
    void fullBookingFlow() {
        ResponseEntity<Map> hold = http.exchange("/events/1/holds", HttpMethod.POST,
                new HttpEntity<>("{\"seatIds\":[1,2]}", headers("alice")), Map.class);
        assertThat(hold.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(hold.getHeaders().getLocation()).isNotNull();
        String holdId = (String) hold.getBody().get("holdId");

        ResponseEntity<Map> taken = http.exchange("/events/1/holds", HttpMethod.POST,
                new HttpEntity<>("{\"seatIds\":[2,3]}", headers("bob")), Map.class);
        assertThat(taken.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        HttpHeaders confirmHeaders = headers("alice");
        confirmHeaders.set("Idempotency-Key", "api-test-1");
        ResponseEntity<Map> first = http.exchange("/holds/" + holdId + "/confirm", HttpMethod.POST,
                new HttpEntity<>(confirmHeaders), Map.class);
        ResponseEntity<Map> retry = http.exchange("/holds/" + holdId + "/confirm", HttpMethod.POST,
                new HttpEntity<>(confirmHeaders), Map.class);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retry.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(retry.getBody().get("bookingId")).isEqualTo(first.getBody().get("bookingId"));
    }

    @Test
    @DisplayName("Bad input gives clean 400s")
    void validation() {
        assertThat(http.exchange("/events/1/holds", HttpMethod.POST,
                new HttpEntity<>("{\"seatIds\":[1]}", headers(null)), Map.class).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);                                   // no X-User-Id
        assertThat(http.exchange("/events/1/holds", HttpMethod.POST,
                new HttpEntity<>("{\"seatIds\":[]}", headers("x")), Map.class).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);                                   // empty list
        assertThat(http.exchange("/events/1/holds", HttpMethod.POST,
                new HttpEntity<>("not json", headers("x")), Map.class).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);                                   // broken body
    }
}
