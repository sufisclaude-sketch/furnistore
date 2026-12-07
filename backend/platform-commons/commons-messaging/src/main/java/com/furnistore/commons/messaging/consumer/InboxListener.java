package com.furnistore.commons.messaging.consumer;

import com.furnistore.commons.messaging.CloudEventHeaders;
import com.furnistore.commons.security.TenantContext;
import jakarta.persistence.EntityManager;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.listener.MessageListener;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Runs one {@link IntegrationEventConsumer} for each record: reads the CloudEvents headers, binds the
 * event's tenant as a system context and, in one transaction, claims the event in the inbox and
 * handles it. A claimed event (redelivery) is skipped. Exceptions propagate to the container's error
 * handler (retry, then dead letter).
 */
final class InboxListener implements MessageListener<String, String> {

    private static final Logger log = LoggerFactory.getLogger(InboxListener.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Native SQL through the JPA entity manager, so it runs on the transaction's Hibernate connection,
     * which carries {@code app.tenant_id} for Row-Level Security.
     */
    private static final String CLAIM = """
            insert into processed_event (tenant_id, consumer, event_id) values (?1, ?2, ?3)
            on conflict do nothing""";

    private final IntegrationEventConsumer consumer;
    private final String inboxKey;
    private final String service;
    private final TransactionTemplate transactions;
    private final EntityManager entityManager;

    InboxListener(IntegrationEventConsumer consumer, String service, TransactionTemplate transactions,
                  EntityManager entityManager) {
        this.consumer = consumer;
        this.service = service;
        this.inboxKey = service + "." + consumer.name();
        this.transactions = transactions;
        this.entityManager = entityManager;
    }

    @Override
    public void onMessage(ConsumerRecord<String, String> record) {
        ConsumedEvent event = read(record);
        TenantContext.runAs(TenantContext.system(event.tenantId(), service), () ->
                transactions.executeWithoutResult(status -> {
                    int claimed = entityManager.createNativeQuery(CLAIM)
                            .setParameter(1, event.tenantId())
                            .setParameter(2, inboxKey)
                            .setParameter(3, event.eventId())
                            .executeUpdate();
                    if (claimed == 0) {
                        log.debug("Skipping event {} on {}: already processed by {}", event.eventId(), record.topic(),
                                inboxKey);
                        return;
                    }
                    consumer.handle(event);
                }));
    }

    static ConsumedEvent read(ConsumerRecord<String, String> record) {
        try {
            UUID eventId = UUID.fromString(required(record, CloudEventHeaders.ID));
            UUID tenantId = UUID.fromString(required(record, CloudEventHeaders.TENANT_ID));
            String type = required(record, CloudEventHeaders.TYPE);
            if (record.value() == null) {
                throw new UnreadableEventException("Record has no body");
            }
            JsonNode body = JSON.readTree(record.value());
            if (!body.isObject()) {
                throw new UnreadableEventException("Body is not a JSON object");
            }
            return new ConsumedEvent(eventId, tenantId, type, record.topic(), body);
        } catch (IllegalArgumentException | JacksonException e) {
            throw new UnreadableEventException("Unreadable event: " + e.getMessage());
        }
    }

    private static String required(ConsumerRecord<String, String> record, String name) {
        @Nullable Header header = record.headers().lastHeader(name);
        if (header == null || header.value() == null) {
            throw new UnreadableEventException("Missing header " + name);
        }
        return new String(header.value(), StandardCharsets.UTF_8);
    }
}
