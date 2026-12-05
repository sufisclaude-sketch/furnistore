package com.furnistore.commons.security;

import com.furnistore.commons.security.access.AccessEventsListener;
import com.furnistore.commons.security.access.AccessSnapshotEvictor;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.KafkaMessageListenerContainer;

import java.util.Properties;
import java.util.UUID;

/**
 * Subscribes services that cache access snapshots to tenant-service's access and tenant events, so
 * role changes apply within seconds instead of after the cache TTL. Every instance uses its own
 * consumer group (each must evict its own cache) and starts at the latest offset.
 * On only when Spring for Apache Kafka is configured and snapshots are cached (tenant-service reads
 * its own database and has nothing to evict)
 * ({@code furnistore.security.access-snapshot.eviction.enabled=false} turns it off).
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration",
        "com.furnistore.commons.security.ResourceServerSecurityAutoConfiguration"})
@ConditionalOnClass({KafkaMessageListenerContainer.class, ConsumerFactory.class})
@ConditionalOnBean({ConsumerFactory.class, AccessSnapshotEvictor.class})
@ConditionalOnProperty(name = "furnistore.security.access-snapshot.eviction.enabled", havingValue = "true",
        matchIfMissing = true)
public class AccessEventsAutoConfiguration {

    @Bean
    KafkaMessageListenerContainer<String, String> accessEventsListenerContainer(
            ConsumerFactory<String, String> consumerFactory, AccessSnapshotEvictor evictor,
            @Value("${spring.application.name:service}") String application) {
        ContainerProperties container = new ContainerProperties(AccessEventsListener.ACCESS_TOPIC, AccessEventsListener.TENANT_TOPIC);
        container.setGroupId("furnistore-access-cache-" + application + "-" + UUID.randomUUID());
        container.setMessageListener(new AccessEventsListener(evictor));
        Properties consumer = new Properties();
        consumer.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest");
        consumer.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        consumer.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        consumer.put(ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, "false");
        container.setKafkaConsumerProperties(consumer);
        container.setMissingTopicsFatal(false);
        return new KafkaMessageListenerContainer<>(consumerFactory, container);
    }
}
