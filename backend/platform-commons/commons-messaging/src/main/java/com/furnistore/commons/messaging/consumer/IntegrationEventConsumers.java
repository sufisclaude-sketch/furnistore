package com.furnistore.commons.messaging.consumer;

import com.furnistore.commons.messaging.MessagingProperties;
import jakarta.persistence.EntityManager;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.context.SmartLifecycle;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.KafkaMessageListenerContainer;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Properties;

/**
 * Starts one Kafka listener container per {@link IntegrationEventConsumer} bean and stops them on
 * shutdown. Each container: group {@code <service>.<name>}, earliest offset, String records,
 * {@link InboxListener}, retries with exponential backoff, then dead-letters to
 * {@link #deadLetterTopic}.
 */
public class IntegrationEventConsumers implements SmartLifecycle {

    private final List<KafkaMessageListenerContainer<String, String>> containers = new ArrayList<>();
    private volatile boolean running;

    public IntegrationEventConsumers(Collection<IntegrationEventConsumer> consumers, String service,
                                     ConsumerFactory<String, String> consumerFactory,
                                     KafkaOperations<String, String> deadLetters, MessagingProperties properties,
                                     TransactionTemplate transactions, EntityManager entityManager) {
        for (IntegrationEventConsumer consumer : consumers) {
            String group = groupId(service, consumer);
            ContainerProperties container = new ContainerProperties(consumer.topics().toArray(String[]::new));
            container.setGroupId(group);
            container.setMessageListener(new InboxListener(consumer, service, transactions, entityManager));
            container.setMissingTopicsFatal(false);
            Properties kafka = new Properties();
            kafka.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
            kafka.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
            kafka.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
            kafka.put(ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, "false");
            container.setKafkaConsumerProperties(kafka);

            KafkaMessageListenerContainer<String, String> listener = new KafkaMessageListenerContainer<>(consumerFactory, container);
            listener.setBeanName("integration-event-consumer-" + consumer.name());
            listener.setCommonErrorHandler(errorHandler(group, deadLetters, properties.consumers()));
            containers.add(listener);
        }
    }

    public static String groupId(String service, IntegrationEventConsumer consumer) {
        return service + "." + consumer.name();
    }

    /** {@code <topic>.<group>.dlt}: per topic and consumer group, so a replay concerns one consumer only. */
    public static String deadLetterTopic(String topic, String group) {
        return topic + "." + group + ".dlt";
    }

    private static DefaultErrorHandler errorHandler(String group, KafkaOperations<String, String> deadLetters,
                                                    MessagingProperties.Consumers retry) {
        // Partition -1: Kafka picks one; the dead-letter topic may have fewer partitions than the source.
        var recoverer = new DeadLetterPublishingRecoverer(deadLetters,
                (record, exception) -> new TopicPartition(deadLetterTopic(record.topic(), group), -1));
        var backOff = new ExponentialBackOffWithMaxRetries(Math.max(0, retry.maxAttempts() - 1));
        backOff.setInitialInterval(retry.initialInterval().toMillis());
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(retry.maxInterval().toMillis());
        var handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(UnreadableEventException.class);
        return handler;
    }

    @Override
    public void start() {
        containers.forEach(KafkaMessageListenerContainer::start);
        running = true;
    }

    @Override
    public void stop() {
        containers.forEach(KafkaMessageListenerContainer::stop);
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
