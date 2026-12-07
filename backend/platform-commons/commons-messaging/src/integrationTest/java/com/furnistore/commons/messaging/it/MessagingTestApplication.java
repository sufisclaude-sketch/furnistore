package com.furnistore.commons.messaging.it;

import com.furnistore.commons.messaging.IntegrationEvent;
import com.furnistore.commons.messaging.MessagingProperties;
import jakarta.persistence.EntityManager;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.Instant;
import java.util.UUID;

@SpringBootApplication
class MessagingTestApplication {

    static final String TOPIC = "furnistore.test.probe.v1";

    /** What a service event looks like: a record implementing IntegrationEvent. */
    record ProbeChanged(UUID eventId, UUID tenantId, UUID probeId, String name, Instant occurredAt)
            implements IntegrationEvent {

        @Override
        public UUID aggregateId() {
            return probeId;
        }

        @Override
        public String topic() {
            return TOPIC;
        }

        @Override
        public String type() {
            return "com.furnistore.test.probe.changed.v1";
        }
    }

    @Bean
    NewTopic probeTopic(MessagingProperties properties) {
        return properties.topic(TOPIC);
    }

    @Bean
    NewTopic inboxProbeTopic(MessagingProperties properties) {
        return properties.topic(ProbeConsumer.TOPIC);
    }

    @Bean
    ProbeConsumer probeConsumer(EntityManager entityManager) {
        return new ProbeConsumer(entityManager);
    }
}
