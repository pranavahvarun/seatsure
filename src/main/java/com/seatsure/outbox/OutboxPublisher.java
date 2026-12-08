package com.seatsure.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Sends one batch of outbox rows to Kafka.
 *
 * Order matters: (1) lock rows, (2) send and WAIT for Kafka's ack, (3) mark them published,
 * (4) commit. If the app crashes after (2) but before (4), the rows are sent again next time.
 * That's "at-least-once", so the consumer must ignore duplicates (it does: it dedups on eventId).
 */
@Service
public class OutboxPublisher {

    private final OutboxRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;
    private final String topic;

    public OutboxPublisher(OutboxRepository outbox, KafkaTemplate<String, String> kafka, ObjectMapper json,
                           @Value("${seatsure.outbox.topic:booking-events}") String topic) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.json = json;
        this.topic = topic;
    }

    @Transactional
    public int publishBatch(int batchSize) throws Exception {
        List<OutboxEvent> batch = outbox.lockUnpublished(batchSize);
        if (batch.isEmpty()) return 0;

        List<CompletableFuture<?>> sends = new ArrayList<>();
        List<UUID> ids = new ArrayList<>();
        for (OutboxEvent e : batch) {
            ProducerRecord<String, String> record =
                    new ProducerRecord<>(topic, e.getAggregateId(), envelope(e));   // key = bookingId -> same partition, in order
            record.headers().add("eventType", e.getType().getBytes(StandardCharsets.UTF_8));
            record.headers().add("eventId", e.getId().toString().getBytes(StandardCharsets.UTF_8));
            sends.add(kafka.send(record));
            ids.add(e.getId());
        }
        // wait for every ack; any failure throws -> transaction rolls back -> rows stay unpublished
        CompletableFuture.allOf(sends.toArray(CompletableFuture[]::new)).get(10, TimeUnit.SECONDS);
        outbox.markPublished(ids);
        return ids.size();
    }

    private String envelope(OutboxEvent e) throws JsonProcessingException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("eventId", e.getId().toString());          // unique per event: the consumer's dedup key
        m.put("type", e.getType());
        m.put("aggregateId", e.getAggregateId());
        m.put("occurredAt", e.getCreatedAt().toString());
        m.put("data", e.getPayload());
        return json.writeValueAsString(m);
    }
}
