package com.furnistore.commons.messaging;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.kafka.config.TopicBuilder;

import java.time.Duration;

/**
 * {@code furnistore.messaging.*}.
 *
 * @param source           CloudEvents {@code source}; defaults to {@code /furnistore/<spring.application.name>}
 * @param resubmitInterval how often events Kafka has not accepted yet are sent again
 * @param resubmitAfter    an unsent event is resubmitted once it is at least this old
 * @param topics           partitions and replicas of topics the service declares
 */
@ConfigurationProperties("furnistore.messaging")
public record MessagingProperties(
        String source,
        @DefaultValue("30s") Duration resubmitInterval,
        @DefaultValue("1m") Duration resubmitAfter,
        @DefaultValue Topics topics) {

    /** Locally one broker (replicas 1); on MSK set replicas 3 and min in-sync replicas 2. */
    public record Topics(@DefaultValue("3") int partitions, @DefaultValue("1") int replicas) {
    }

    /** A topic declaration created at start-up by Spring's {@code KafkaAdmin} if it does not exist. */
    public NewTopic topic(String name) {
        return TopicBuilder.name(name).partitions(topics.partitions()).replicas(topics.replicas()).build();
    }
}
