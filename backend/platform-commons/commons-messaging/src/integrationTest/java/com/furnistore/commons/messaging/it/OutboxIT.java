package com.furnistore.commons.messaging.it;

import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.messaging.CloudEventHeaders;
import com.furnistore.commons.test.FurniStoreKafka;
import com.furnistore.commons.test.FurniStorePostgres;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The outbox end to end: an event published inside a transaction reaches Kafka after commit with
 * the agreed key, CloudEvents headers and JSON body; a rolled-back transaction publishes nothing.
 */
@SpringBootTest(classes = MessagingTestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.application.name=messaging-test",
        "spring.modulith.events.jdbc.schema-initialization.enabled=false",
        "spring.modulith.events.completion-mode=delete",
        "spring.jpa.hibernate.ddl-auto=validate"
})
class OutboxIT {

    static final JsonMapper JSON = JsonMapper.builder().build();

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        FurniStorePostgres.register(registry);
        FurniStoreKafka.register(registry);
    }

    @Autowired
    ApplicationEventPublisher events;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void shouldSendCommittedEventToKafkaWithKeyHeadersAndBody() {
        UUID tenant = UUID.randomUUID();
        UUID probe = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var event = new MessagingTestApplication.ProbeChanged(UuidV7.next(), tenant, probe, "Riyadh Showroom", now);

        transactions.executeWithoutResult(status -> events.publishEvent(event));

        List<ConsumerRecord<String, String>> records = FurniStoreKafka.await(MessagingTestApplication.TOPIC,
                record -> event.eventId().toString().equals(FurniStoreKafka.header(record, CloudEventHeaders.ID)),
                Duration.ofSeconds(30));
        assertThat(records).singleElement().satisfies(record -> {
            assertThat(record.key()).isEqualTo(tenant + ":" + probe);
            assertThat(FurniStoreKafka.header(record, CloudEventHeaders.SPEC_VERSION)).isEqualTo("1.0");
            assertThat(FurniStoreKafka.header(record, CloudEventHeaders.TYPE)).isEqualTo("com.furnistore.test.probe.changed.v1");
            assertThat(FurniStoreKafka.header(record, CloudEventHeaders.SOURCE)).isEqualTo("/furnistore/messaging-test");
            assertThat(FurniStoreKafka.header(record, CloudEventHeaders.TENANT_ID)).isEqualTo(tenant.toString());
            assertThat(FurniStoreKafka.header(record, CloudEventHeaders.SUBJECT)).isEqualTo(probe.toString());
            assertThat(FurniStoreKafka.header(record, CloudEventHeaders.TIME)).isEqualTo(now.toString());
            JsonNode body = JSON.readTree(record.value());
            assertThat(body.path("name").asString()).isEqualTo("Riyadh Showroom");
            assertThat(body.path("tenantId").asString()).isEqualTo(tenant.toString());
            assertThat(body.has("topic")).as("routing data is not part of the body").isFalse();
        });
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("select count(*) from event_publication where serialized_event like ?",
                        Integer.class, "%" + event.eventId() + "%")).as("completed entry deleted").isZero());
    }

    @Test
    void shouldPublishNothingWhenTheTransactionRollsBack() {
        var event = new MessagingTestApplication.ProbeChanged(UuidV7.next(), UUID.randomUUID(), UUID.randomUUID(),
                "never", Instant.now());

        transactions.executeWithoutResult(status -> {
            events.publishEvent(event);
            status.setRollbackOnly();
        });

        assertThat(jdbc.queryForObject("select count(*) from event_publication where serialized_event like ?",
                Integer.class, "%" + event.eventId() + "%")).isZero();
        assertThat(FurniStoreKafka.await(MessagingTestApplication.TOPIC,
                record -> event.eventId().toString().equals(FurniStoreKafka.header(record, CloudEventHeaders.ID)),
                Duration.ofSeconds(3))).isEmpty();
    }

    @Test
    void shouldCreateTheOutboxTableAsPlatformMigrationOwnedByTheMigrator() {
        assertThat(jdbc.queryForObject("select tableowner from pg_tables where tablename = 'event_publication'",
                String.class)).isEqualTo(FurniStorePostgres.MIGRATOR_USER);
        assertThat(jdbc.queryForObject("select count(*) from flyway_platform_history where version = '2' and success",
                Integer.class)).isEqualTo(1);
    }
}
