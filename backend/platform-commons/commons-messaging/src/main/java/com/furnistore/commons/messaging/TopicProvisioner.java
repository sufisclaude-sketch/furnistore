package com.furnistore.commons.messaging;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Creates (or reconfigures) the service's topics when Kafka was not ready at start-up. Spring's
 * {@link KafkaAdmin} tries once while the application starts and, with {@code fail-fast: false}, only
 * logs a failure; without this the topics would be missing until the next restart and every event
 * would wait in the outbox. Retries every {@code resubmit-interval} until one attempt succeeds, so the
 * outbox resubmission that follows finds the topics.
 */
public class TopicProvisioner {

    private static final Logger log = LoggerFactory.getLogger(TopicProvisioner.class);

    private final @Nullable KafkaAdmin admin;
    private volatile boolean provisioned;

    /** @param admin null when the service has no Kafka admin (nothing to provision) */
    public TopicProvisioner(@Nullable KafkaAdmin admin) {
        this.admin = admin;
    }

    @Scheduled(fixedDelayString = "${furnistore.messaging.resubmit-interval:30s}",
            initialDelayString = "${furnistore.messaging.resubmit-interval:30s}")
    public void provision() {
        if (provisioned || admin == null) {
            return;
        }
        try {
            // After start-up, KafkaAdmin throws when Kafka is not reachable; returning (true, or false when
            // the service declares no topics) means there is nothing left to do.
            admin.initialize();
            provisioned = true;
            log.debug("Kafka topics are in place");
        } catch (RuntimeException e) {
            log.warn("Kafka topics not configured yet, retrying: {}", e.getMessage());
        }
    }

    boolean isProvisioned() {
        return provisioned;
    }
}
