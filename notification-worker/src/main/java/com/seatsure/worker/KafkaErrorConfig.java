package com.seatsure.worker;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * A message that keeps failing (e.g. broken JSON) is a "poison pill": without this, the worker would
 * retry it forever and block everything behind it. Retry a few times, then park it on
 * booking-events-dlt (dead-letter topic) for a human to inspect, and move on.
 */
@Configuration
public class KafkaErrorConfig {

    @Bean
    DefaultErrorHandler errorHandler(KafkaTemplate<Object, Object> template,
                                     @Value("${worker.retry.attempts:3}") long attempts,
                                     @Value("${worker.retry.backoff-ms:500}") long backoffMs) {
        return new DefaultErrorHandler(new DeadLetterPublishingRecoverer(template),
                new FixedBackOff(backoffMs, attempts));
    }
}
