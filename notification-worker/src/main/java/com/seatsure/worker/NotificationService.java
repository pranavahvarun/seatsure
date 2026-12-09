package com.seatsure.worker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Turns a BookingConfirmed event into exactly one notification, even though Kafka delivers
 * "at least once" (the same event can arrive twice).
 *
 * How: insert the eventId into processed_event FIRST, in the same transaction as the notification.
 * If the eventId is already there, it's a duplicate: skip it. Either both rows commit or neither does.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Counter sent;
    private final Counter duplicates;

    public NotificationService(JdbcTemplate jdbc, ObjectMapper json, MeterRegistry metrics) {
        this.jdbc = jdbc;
        this.json = json;
        this.sent = Counter.builder("seatsure.notifications").tag("result", "sent").register(metrics);
        this.duplicates = Counter.builder("seatsure.notifications").tag("result", "duplicate").register(metrics);
    }

    /** Returns true if a notification was sent, false if this was a duplicate. */
    @Transactional
    public boolean handle(String message) throws Exception {
        JsonNode event = json.readTree(message);                // malformed JSON throws -> retried -> DLT
        UUID eventId = UUID.fromString(event.get("eventId").asText());
        String type = event.get("type").asText();

        int fresh = jdbc.update("INSERT INTO processed_event (event_id) VALUES (?) ON CONFLICT DO NOTHING", eventId);
        if (fresh == 0) {
            log.info("duplicate event {} ignored", eventId);
            duplicates.increment();
            return false;
        }
        if (!"BookingConfirmed".equals(type)) {
            return false;                                       // not for us, but remembered as processed
        }

        JsonNode data = event.get("data");
        UUID bookingId = UUID.fromString(data.get("bookingId").asText());
        String userId = data.get("userId").asText();
        List<String> seats = new ArrayList<>();
        data.get("seats").forEach(s -> seats.add(s.asText()));
        String text = "Hi %s, your booking is confirmed: seats %s, total Rs.%s. Booking id %s"
                .formatted(userId, String.join(", ", seats), data.get("amount").asText(), bookingId);

        jdbc.update("""
                INSERT INTO notification (event_id, booking_id, user_id, channel, message)
                VALUES (?, ?, ?, 'EMAIL', ?)""", eventId, bookingId, userId, text);
        log.info("EMAIL to {}: {}", userId, text);
        sent.increment();
        return true;
    }
}
