package com.furnistore.commons.messaging;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Role;
import org.springframework.core.env.Environment;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.modulith.events.EventExternalizationConfiguration;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.RoutingTarget;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Outbox wiring (ADR-0003): every {@link IntegrationEvent} published inside a transaction is stored
 * in {@code event_publication} (platform migration V2) and sent to its Kafka topic after commit, with
 * key {@code tenantId:aggregateId} and CloudEvents headers. Other application events stay in-process.
 */
@AutoConfiguration(beforeName = "org.springframework.modulith.events.config.EventExternalizationAutoConfiguration")
@ConditionalOnClass(EventExternalizationConfiguration.class)
@EnableConfigurationProperties(MessagingProperties.class)
@EnableScheduling
public class MessagingAutoConfiguration {

    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    static EventExternalizationConfiguration furniStoreEventExternalization(Environment environment) {
        String source = environment.getProperty("furnistore.messaging.source",
                "/furnistore/" + environment.getProperty("spring.application.name", "unknown"));
        return EventExternalizationConfiguration.externalizing()
                .selectByType(IntegrationEvent.class)
                .routeAll(event -> RoutingTarget.forTarget(((IntegrationEvent) event).topic())
                        .andKey(((IntegrationEvent) event).key()))
                .headers(event -> CloudEventHeaders.of((IntegrationEvent) event, source))
                .build();
    }

    @Bean
    @ConditionalOnBean(FailedEventPublications.class)
    IncompletePublicationResubmitter incompletePublicationResubmitter(FailedEventPublications publications,
                                                                      MessagingProperties properties) {
        return new IncompletePublicationResubmitter(publications, properties);
    }

    @Bean
    TopicProvisioner topicProvisioner(ObjectProvider<KafkaAdmin> admin) {
        return new TopicProvisioner(admin.getIfAvailable());
    }
}
