package com.furnistore.catalog.shared.infrastructure;

import com.furnistore.catalog.pricing.api.event.PriceChanged;
import com.furnistore.catalog.product.api.event.ProductChanged;
import com.furnistore.catalog.product.api.event.VariantChanged;
import com.furnistore.commons.messaging.MessagingProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaAdmin;

/**
 * The topics catalog-service publishes to. All are state topics (event-carried state transfer:
 * inventory keeps a variant snapshot, billing a price cache), so they are compacted: the latest event
 * per product, variant and price stays, and a service that starts later still learns them all.
 */
@Configuration(proxyBeanMethods = false)
class TopicConfiguration {

    @Bean
    KafkaAdmin.NewTopics catalogServiceTopics(MessagingProperties messaging) {
        return new KafkaAdmin.NewTopics(
                messaging.compactedTopic(ProductChanged.TOPIC),
                messaging.compactedTopic(VariantChanged.TOPIC),
                messaging.compactedTopic(PriceChanged.TOPIC));
    }
}
