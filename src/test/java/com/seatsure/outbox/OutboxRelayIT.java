package com.seatsure.outbox;

import com.seatsure.booking.BookingDtos.ConfirmResult;
import com.seatsure.booking.BookingService;
import com.seatsure.hold.HoldDtos.HoldResponse;
import com.seatsure.hold.HoldService;
import com.seatsure.support.IntegrationTest;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.kafka.KafkaConnectionDetails;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** A confirmed booking reaches Kafka through the outbox, and the row is marked as sent. */
class OutboxRelayIT extends IntegrationTest {

    @Autowired HoldService holds;
    @Autowired BookingService bookings;
    @Autowired KafkaConnectionDetails kafka;

    @Test
    @DisplayName("BookingConfirmed is published to Kafka and the outbox row gets published_at")
    void bookingEventReachesKafka() {
        HoldResponse h = holds.createHold(EVENT_ID, "alice", List.of(60L, 61L));
        ConfirmResult r = bookings.confirm(h.holdId(), "alice", "relay-test-" + UUID.randomUUID());
        String bookingId = r.booking().bookingId().toString();

        // the relay runs every 500 ms; wait until it marks the row as sent
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(count("SELECT count(*) FROM outbox WHERE published_at IS NOT NULL")).isEqualTo(1));

        // and the message really is on the topic, keyed by bookingId
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafka.getBootstrapServers()),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of("booking-events"));
            await().atMost(Duration.ofSeconds(15)).until(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(rec -> {
                    if (bookingId.equals(rec.key())) found.add(rec);
                });
                return !found.isEmpty();
            });
        }
        ConsumerRecord<String, String> msg = found.get(0);
        assertThat(msg.value()).contains("\"type\":\"BookingConfirmed\"").contains(bookingId).contains("C10").contains("C11");   // seat ids 60,61 = row C (25 per row)
        assertThat(new String(msg.headers().lastHeader("eventType").value())).isEqualTo("BookingConfirmed");
        System.out.println("[proof] outbox: booking " + bookingId.substring(0, 8) + "… published to Kafka, row marked sent");
    }

    @Test
    @DisplayName("The outbox-pending gauge returns to 0 once the relay catches up")
    void lagDrainsToZero() {
        for (int i = 0; i < 5; i++) {
            HoldResponse h = holds.createHold(EVENT_ID, "u" + i, List.of(70L + i));
            bookings.confirm(h.holdId(), "u" + i, "lag-" + i + "-" + UUID.randomUUID());
        }
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(count("SELECT count(*) FROM outbox WHERE published_at IS NULL")).isZero());
    }
}
