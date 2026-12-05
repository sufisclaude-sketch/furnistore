package com.furnistore.commons.security.access;

import com.furnistore.commons.security.AccessEventsAutoConfiguration;
import com.furnistore.commons.test.FurniStoreKafka;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * tenant-service's access and tenant events evict cached snapshots in every service instance:
 * a role change evicts that user, a tenant change (e.g. suspension) evicts the whole tenant.
 */
class AccessEventsIT {

    record Eviction(UUID tenantId, @Nullable UUID userId) {
    }

    static class RecordingEvictor implements AccessSnapshotEvictor {
        final List<Eviction> evictions = new CopyOnWriteArrayList<>();

        @Override
        public void evict(UUID tenantId, @Nullable UUID userId) {
            evictions.add(new Eviction(tenantId, userId));
        }
    }

    final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(KafkaAutoConfiguration.class, AccessEventsAutoConfiguration.class))
            .withPropertyValues("spring.kafka.bootstrap-servers=" + FurniStoreKafka.bootstrapServers(),
                    "spring.application.name=catalog-service")
            .withBean(RecordingEvictor.class, RecordingEvictor::new);

    @Test
    void shouldEvictTheUserOnAccessEventsAndTheTenantOnTenantEvents() {
        UUID tenant = UUID.randomUUID();
        FurniStoreKafka.createTopics(AccessEventsListener.ACCESS_TOPIC, AccessEventsListener.TENANT_TOPIC);
        UUID user = UUID.randomUUID();
        runner.run(context -> {
            RecordingEvictor evictor = context.getBean(RecordingEvictor.class);
            try (KafkaProducer<String, String> producer = producer()) {
                // The listener starts at the latest offset: resend until its partitions are assigned.
                await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofSeconds(1)).untilAsserted(() -> {
                    producer.send(new ProducerRecord<>(AccessEventsListener.ACCESS_TOPIC, tenant + ":" + user,
                            "{\"tenantId\":\"" + tenant + "\",\"userId\":\"" + user + "\",\"reason\":\"ROLES_CHANGED\"}")).get();
                    assertThat(evictor.evictions).contains(new Eviction(tenant, user));
                });
                producer.send(new ProducerRecord<>(AccessEventsListener.TENANT_TOPIC, tenant + ":" + tenant,
                        "{\"tenantId\":\"" + tenant + "\",\"status\":\"SUSPENDED\"}")).get();
                producer.send(new ProducerRecord<>(AccessEventsListener.ACCESS_TOPIC, "x", "not json")).get();
                await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                        assertThat(evictor.evictions).contains(new Eviction(tenant, null)));
            }
        });
    }

    @Test
    void shouldStayOffWhenDisabledOrWithoutAnEvictingCache() {
        runner.withPropertyValues("furnistore.security.access-snapshot.eviction.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean("accessEventsListenerContainer"));
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(KafkaAutoConfiguration.class, AccessEventsAutoConfiguration.class))
                .run(context -> assertThat(context).doesNotHaveBean("accessEventsListenerContainer"));
    }

    @Test
    void shouldIgnoreUserIdOnTenantTopicAndSkipBrokenMessages() {
        RecordingEvictor evictor = new RecordingEvictor();
        AccessEventsListener listener = new AccessEventsListener(evictor);
        UUID tenant = UUID.randomUUID();

        listener.onMessage(new ConsumerRecord<>(AccessEventsListener.TENANT_TOPIC, 0, 0, "k",
                "{\"tenantId\":\"" + tenant + "\",\"userId\":\"" + UUID.randomUUID() + "\"}"));
        listener.onMessage(new ConsumerRecord<>(AccessEventsListener.ACCESS_TOPIC, 0, 1, "k", "{\"userId\":\"oops\"}"));

        assertThat(evictor.evictions).containsExactly(new Eviction(tenant, null));
    }

    private static KafkaProducer<String, String> producer() {
        return new KafkaProducer<>(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, FurniStoreKafka.bootstrapServers()),
                new StringSerializer(), new StringSerializer());
    }
}
