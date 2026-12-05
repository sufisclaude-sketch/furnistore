package com.furnistore.tenant.shared.infrastructure;

import com.furnistore.commons.messaging.MessagingProperties;
import com.furnistore.tenant.access.api.event.AccessChanged;
import com.furnistore.tenant.branch.api.event.BranchChanged;
import com.furnistore.tenant.branch.api.event.LocationChanged;
import com.furnistore.tenant.tenant.api.event.SettingsChanged;
import com.furnistore.tenant.tenant.api.event.TenantChanged;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaAdmin;

/**
 * The topics tenant-service publishes to. Spring's {@code KafkaAdmin} creates missing ones at start-up
 * (partitions and replicas from {@code furnistore.messaging.topics}); existing topics are left alone.
 */
@Configuration(proxyBeanMethods = false)
class TopicConfiguration {

    @Bean
    KafkaAdmin.NewTopics tenantServiceTopics(MessagingProperties messaging) {
        return new KafkaAdmin.NewTopics(
                messaging.topic(TenantChanged.TOPIC),
                messaging.topic(SettingsChanged.TOPIC),
                messaging.topic(BranchChanged.TOPIC),
                messaging.topic(LocationChanged.TOPIC),
                messaging.topic(AccessChanged.TOPIC));
    }
}
