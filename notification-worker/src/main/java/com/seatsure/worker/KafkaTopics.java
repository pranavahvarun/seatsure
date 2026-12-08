package com.seatsure.worker;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * The worker declares the same topic as booking-api (3 partitions). Whichever app starts first
 * creates it, so the worker can never auto-create a 1-partition topic and miss events on the others.
 */
@Configuration
public class KafkaTopics {

    @Bean
    NewTopic bookingEvents(@Value("${worker.topic:booking-events}") String topic) {
        return TopicBuilder.name(topic).partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic bookingEventsDlt(@Value("${worker.topic:booking-events}") String topic) {
        return TopicBuilder.name(topic + "-dlt").partitions(1).replicas(1).build();
    }
}
