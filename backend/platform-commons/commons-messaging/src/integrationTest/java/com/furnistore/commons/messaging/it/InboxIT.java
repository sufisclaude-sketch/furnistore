package com.furnistore.commons.messaging.it;

import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.messaging.CloudEventHeaders;
import com.furnistore.commons.messaging.consumer.IntegrationEventConsumers;
import com.furnistore.commons.test.FurniStoreKafka;
import com.furnistore.commons.test.FurniStorePostgres;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The inbox end to end: each event is handled once per consumer even when delivered twice; a failing
 * handler rolls back (its writes and the inbox claim), is retried, and goes to the dead-letter topic
 * after the last attempt; an unreadable record goes there at once.
 */
@SpringBootTest(classes = MessagingTestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.application.name=messaging-test",
        "spring.modulith.events.jdbc.schema-initialization.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate",
        "furnistore.messaging.consumers.max-attempts=3",
        "furnistore.messaging.consumers.initial-interval=100ms",
        "furnistore.messaging.consumers.max-interval=200ms"
})
class InboxIT {

    private static final String DEAD_LETTERS = ProbeConsumer.TOPIC + ".messaging-test.probe.dlt";
    private static final KafkaProducer<String, String> PRODUCER = new KafkaProducer<>(Map.of(
            ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, FurniStoreKafka.bootstrapServers()),
            new StringSerializer(), new StringSerializer());

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        FurniStorePostgres.register(registry);
        FurniStoreKafka.register(registry);
    }

    @Autowired
    ProbeConsumer consumer;

    @Autowired
    JdbcTemplate jdbc;

    @AfterAll
    static void closeProducer() {
        PRODUCER.close();
    }

    @Test
    void shouldUseGroupAndDeadLetterNamesOfTheConvention() {
        assertThat(IntegrationEventConsumers.deadLetterTopic(ProbeConsumer.TOPIC,
                IntegrationEventConsumers.groupId("messaging-test", consumer))).isEqualTo(DEAD_LETTERS);
    }

    @Test
    void shouldHandleEventOnce_whenDeliveredTwice() throws Exception {
        UUID tenant = UUID.randomUUID();
        UUID event = UuidV7.next();
        send(event, tenant, "{\"name\":\"Riyadh Showroom\"}");
        send(event, tenant, "{\"name\":\"Riyadh Showroom\"}");
        UUID marker = UuidV7.next();
        send(marker, tenant, "{\"name\":\"marker\"}");

        // Same partition (same key), so the duplicate was processed before the marker.
        await().atMost(Duration.ofSeconds(30)).until(() -> consumer.attempts(marker) == 1);
        assertThat(consumer.attempts(event)).isEqualTo(1);
        assertThat(rows(event)).isEqualTo(1);
    }

    @Test
    void shouldRollBackAndRetry_whenHandlerFailsOnce() throws Exception {
        UUID event = UuidV7.next();
        send(event, UUID.randomUUID(), "{\"fail\":\"once\"}");

        await().atMost(Duration.ofSeconds(30)).until(() -> rows(event) == 1);
        assertThat(consumer.attempts(event)).isEqualTo(2);
    }

    @Test
    void shouldDeadLetterAfterLastAttempt_whenHandlerKeepsFailing() throws Exception {
        UUID event = UuidV7.next();
        send(event, UUID.randomUUID(), "{\"fail\":\"always\"}");

        var dead = FurniStoreKafka.await(DEAD_LETTERS,
                record -> event.toString().equals(FurniStoreKafka.header(record, CloudEventHeaders.ID)), Duration.ofSeconds(60));
        assertThat(dead).singleElement().satisfies(record -> assertThat(record.value()).contains("always"));
        assertThat(consumer.attempts(event)).isEqualTo(3);
        assertThat(rows(event)).as("every attempt rolled back").isZero();
    }

    @Test
    void shouldDeadLetterAtOnce_whenEventIsUnreadable() throws Exception {
        UUID event = UuidV7.next();
        send(event, null, "{\"name\":\"no tenant header\"}");

        var dead = FurniStoreKafka.await(DEAD_LETTERS,
                record -> event.toString().equals(FurniStoreKafka.header(record, CloudEventHeaders.ID)), Duration.ofSeconds(60));
        assertThat(dead).hasSize(1);
        assertThat(consumer.attempts(event)).isZero();
    }

    private int rows(UUID event) {
        Integer count = jdbc.queryForObject("select count(*) from messaging_probe where id = ?", Integer.class, event);
        return count == null ? 0 : count;
    }

    private static void send(UUID eventId, @Nullable UUID tenantId, String body) throws Exception {
        String key = (tenantId == null ? "none" : tenantId) + ":probe";
        var record = new ProducerRecord<>(ProbeConsumer.TOPIC, key, body);
        record.headers().add(CloudEventHeaders.ID, eventId.toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add(CloudEventHeaders.TYPE, "com.furnistore.test.probe.changed.v1".getBytes(StandardCharsets.UTF_8));
        if (tenantId != null) {
            record.headers().add(CloudEventHeaders.TENANT_ID, tenantId.toString().getBytes(StandardCharsets.UTF_8));
        }
        PRODUCER.send(record).get();
    }
}
