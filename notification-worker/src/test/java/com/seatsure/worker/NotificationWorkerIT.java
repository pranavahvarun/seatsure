package com.seatsure.worker;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.kafka.KafkaConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.redpanda.RedpandaContainer;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
@ActiveProfiles("test")
@Import(NotificationWorkerIT.Containers.class)
class NotificationWorkerIT {

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {
        @Bean @ServiceConnection
        PostgreSQLContainer<?> postgres() { return new PostgreSQLContainer<>("postgres:16"); }

        @Bean @ServiceConnection
        RedpandaContainer redpanda() { return new RedpandaContainer("docker.redpanda.com/redpandadata/redpanda:v24.1.1"); }
    }

    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired JdbcTemplate jdbc;
    @Autowired KafkaConnectionDetails kafkaDetails;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM notification");
        jdbc.update("DELETE FROM processed_event");
    }

    private String event(UUID eventId, UUID bookingId) {
        return """
                {"eventId":"%s","type":"BookingConfirmed","aggregateId":"%s","occurredAt":"2027-03-20T13:00:00Z",
                 "data":{"bookingId":"%s","eventId":1,"userId":"alice","amount":1000.00,"seats":["A1","A2"],"paymentRef":"pay_x"}}
                """.formatted(eventId, bookingId, bookingId);
    }

    private int count(String sql) { return jdbc.queryForObject(sql, Integer.class); }

    @Test
    @DisplayName("The same event delivered 3 times -> exactly 1 notification")
    void duplicatesAreIgnored() throws Exception {
        UUID eventId = UUID.randomUUID(), bookingId = UUID.randomUUID();
        for (int i = 0; i < 3; i++) {
            kafka.send("booking-events", bookingId.toString(), event(eventId, bookingId)).get();
        }
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(count("SELECT count(*) FROM processed_event")).isEqualTo(1));
        Thread.sleep(1500);                                        // give the duplicates time to arrive
        assertThat(count("SELECT count(*) FROM notification")).isEqualTo(1);
        System.out.println("[proof] worker: same event delivered 3x -> 1 notification (dedup on eventId)");
    }

    @Test
    @DisplayName("A broken message is retried, then moved to the dead-letter topic; the worker keeps going")
    void poisonMessageGoesToDlt() throws Exception {
        UUID goodEvent = UUID.randomUUID(), booking = UUID.randomUUID();
        kafka.send("booking-events", "bad", "{ this is not json").get();
        kafka.send("booking-events", booking.toString(), event(goodEvent, booking)).get();

        // the good message behind the poison one is still processed
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(count("SELECT count(*) FROM notification")).isEqualTo(1));

        AtomicBoolean seenInDlt = new AtomicBoolean(false);
        try (KafkaConsumer<String, String> c = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafkaDetails.getBootstrapServers()),
                ConsumerConfig.GROUP_ID_CONFIG, "dlt-check-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            c.subscribe(List.of("booking-events-dlt"));
            await().atMost(Duration.ofSeconds(20)).until(() -> {
                c.poll(Duration.ofMillis(500)).forEach(r -> { if ("bad".equals(r.key())) seenInDlt.set(true); });
                return seenInDlt.get();
            });
        }
        assertThat(seenInDlt).isTrue();
        System.out.println("[proof] worker: poison message -> retried -> dead-letter topic; next message still processed");
    }
}
