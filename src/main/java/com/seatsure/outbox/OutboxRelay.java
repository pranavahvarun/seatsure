package com.seatsure.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every 500 ms: push pending outbox events to Kafka. If Kafka is down, it just retries next tick. */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxPublisher publisher;
    private final int batchSize;

    public OutboxRelay(OutboxPublisher publisher, OutboxRepository outbox, MeterRegistry metrics,
                       @Value("${seatsure.outbox.batch-size:100}") int batchSize) {
        this.publisher = publisher;
        this.batchSize = batchSize;
        // "outbox lag": how many events are waiting. Goes up when Kafka is down, back to 0 when it recovers.
        Gauge.builder("seatsure.outbox.pending", outbox, OutboxRepository::countByPublishedAtIsNull)
                .register(metrics);
    }

    @Scheduled(fixedDelayString = "${seatsure.outbox.relay-interval-ms:500}")
    public void run() {
        try {
            int total = 0, n;
            do {
                n = publisher.publishBatch(batchSize);
                total += n;
            } while (n == batchSize);
            if (total > 0) log.info("outbox relay published {} event(s)", total);
        } catch (Exception e) {
            log.warn("outbox relay could not publish (will retry): {}", e.getMessage());
        }
    }
}
