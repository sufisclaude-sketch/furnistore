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
 * (partitions and replicas from {@code furnistore.messaging.topics}). Tenant, settings, branch and location
 * are state topics: compacted, so services that start later still learn the latest state of every
 * tenant, branch and location (existing topics are switched, {@code spring.kafka.admin.modify-topic-configs}).
 * Access changes only matter briefly (cache eviction) and keep the delete policy.
 */
@Configuration(proxyBeanMethods = false)
class TopicConfiguration {

    @Bean
    KafkaAdmin.NewTopics tenantServiceTopics(MessagingProperties messaging) {
        return new KafkaAdmin.NewTopics(
                messaging.compactedTopic(TenantChanged.TOPIC),
                messaging.compactedTopic(SettingsChanged.TOPIC),
                messaging.compactedTopic(BranchChanged.TOPIC),
                messaging.compactedTopic(LocationChanged.TOPIC),
                messaging.topic(AccessChanged.TOPIC));
    }
}
