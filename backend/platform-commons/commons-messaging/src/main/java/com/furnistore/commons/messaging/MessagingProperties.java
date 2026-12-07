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
 * @param consumers        retries of a failing event consumer before the record is dead-lettered
 */
@ConfigurationProperties("furnistore.messaging")
public record MessagingProperties(
        String source,
        @DefaultValue("30s") Duration resubmitInterval,
        @DefaultValue("1m") Duration resubmitAfter,
        @DefaultValue Topics topics,
        @DefaultValue Consumers consumers) {

    /** Locally one broker (replicas 1); on MSK set replicas 3 and min in-sync replicas 2. */
    public record Topics(@DefaultValue("3") int partitions, @DefaultValue("1") int replicas) {
    }

    /**
     * @param maxAttempts     deliveries of one record (first try included) before it is dead-lettered
     * @param initialInterval first backoff, doubled on each retry
     * @param maxInterval     longest backoff
     */
    public record Consumers(@DefaultValue("5") int maxAttempts, @DefaultValue("1s") Duration initialInterval,
                            @DefaultValue("30s") Duration maxInterval) {
    }

    /**
     * An event topic (delete policy, default retention), created at start-up by Spring's
     * {@code KafkaAdmin} if it does not exist. For events that matter only for a while, e.g. access changes.
     */
    public NewTopic topic(String name) {
        return TopicBuilder.name(name).partitions(topics.partitions()).replicas(topics.replicas()).build();
    }

    /**
     * A state topic (event-carried state transfer): compacted, so the latest event per key (tenant +
     * aggregate) is kept forever and a consumer that starts later still learns every aggregate's
     * current state. With {@code spring.kafka.admin.modify-topic-configs=true} an existing topic is
     * switched to compaction at start-up.
     */
    public NewTopic compactedTopic(String name) {
        return TopicBuilder.name(name).partitions(topics.partitions()).replicas(topics.replicas()).compact().build();
    }
}
