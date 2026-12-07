package com.furnistore.commons.messaging.consumer;

import com.furnistore.commons.messaging.MessagingProperties;
import jakarta.persistence.EntityManager;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;

/**
 * Runs every {@link IntegrationEventConsumer} bean of the service with the inbox (platform migration
 * V3 {@code processed_event}) and declares their dead-letter topics. Off when the service declares no
 * consumer.
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration",
        "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration",
        "org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration"})
@ConditionalOnBean({IntegrationEventConsumer.class, ConsumerFactory.class, ProducerFactory.class,
        PlatformTransactionManager.class})
@EnableConfigurationProperties(MessagingProperties.class)
public class EventConsumersAutoConfiguration {

    @Bean
    @SuppressWarnings("unchecked")
    IntegrationEventConsumers integrationEventConsumers(ObjectProvider<IntegrationEventConsumer> consumers,
                                                        @Value("${spring.application.name}") String service,
                                                        ConsumerFactory<?, ?> consumerFactory,
                                                        ProducerFactory<?, ?> producerFactory,
                                                        MessagingProperties properties,
                                                        PlatformTransactionManager transactionManager,
                                                        EntityManager entityManager) {
        // Dead letters keep the original key and value as strings, whatever the service's producer serializers are.
        var deadLetters = new KafkaTemplate<>((ProducerFactory<String, String>) producerFactory, Map.of(
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
        return new IntegrationEventConsumers(consumers.orderedStream().toList(), service,
                (ConsumerFactory<String, String>) consumerFactory, deadLetters, properties,
                new TransactionTemplate(transactionManager), entityManager);
    }

    @Bean
    KafkaAdmin.NewTopics deadLetterTopics(ObjectProvider<IntegrationEventConsumer> consumers,
                                          @Value("${spring.application.name}") String service,
                                          MessagingProperties properties) {
        List<NewTopic> topics = consumers.orderedStream()
                .flatMap(consumer -> consumer.topics().stream().map(topic -> IntegrationEventConsumers
                        .deadLetterTopic(topic, IntegrationEventConsumers.groupId(service, consumer))))
                .distinct()
                .map(name -> TopicBuilder.name(name).partitions(1).replicas(properties.topics().replicas()).build())
                .toList();
        return new KafkaAdmin.NewTopics(topics.toArray(NewTopic[]::new));
    }
}
