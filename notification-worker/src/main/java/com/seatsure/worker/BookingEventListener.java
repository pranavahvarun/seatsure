package com.seatsure.worker;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Reads the booking-events topic. Kafka's offset is committed only AFTER handle() returns, so a
 * crash mid-way means the message is delivered again, and the dedup ledger makes that harmless.
 */
@Component
public class BookingEventListener {

    private final NotificationService service;

    public BookingEventListener(NotificationService service) { this.service = service; }

    @KafkaListener(topics = "${worker.topic:booking-events}", concurrency = "3")   // 3 threads = 3 partitions
    public void onMessage(ConsumerRecord<String, String> record) throws Exception {
        service.handle(record.value());
    }
}
