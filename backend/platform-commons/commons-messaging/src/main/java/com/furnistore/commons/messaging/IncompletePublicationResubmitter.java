package com.furnistore.commons.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Sends again every outbox entry whose delivery failed (broker down, network error) once it is at
 * least {@code resubmit-after} old. Entries stuck in flight (e.g. the instance died) are marked failed
 * by Modulith's staleness monitor ({@code spring.modulith.events.staleness.*}) and picked up here.
 * Together with republishing on restart this gives at-least-once delivery.
 */
public class IncompletePublicationResubmitter {

    private static final Logger log = LoggerFactory.getLogger(IncompletePublicationResubmitter.class);

    private final FailedEventPublications publications;
    private final MessagingProperties properties;

    public IncompletePublicationResubmitter(FailedEventPublications publications, MessagingProperties properties) {
        this.publications = publications;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${furnistore.messaging.resubmit-interval:30s}",
            initialDelayString = "${furnistore.messaging.resubmit-interval:30s}")
    public void resubmit() {
        try {
            publications.resubmit(ResubmissionOptions.defaults().withMinAge(properties.resubmitAfter()));
        } catch (RuntimeException e) {
            log.warn("Resubmitting unsent events failed: {}", e.getMessage());
        }
    }
}
