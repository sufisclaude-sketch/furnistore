package com.furnistore.commons.messaging;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.modulith.events.EventExternalizationConfiguration;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class MessagingConfigurationTest {

    record SampleEvent(UUID eventId, UUID tenantId, UUID aggregateId, Instant occurredAt) implements IntegrationEvent {
        @Override
        public String topic() {
            return "furnistore.sample.thing.v1";
        }

        @Override
        public String type() {
            return "com.furnistore.sample.thing.changed.v1";
        }
    }

    record InternalEvent(String name) {
    }

    final SampleEvent event = new SampleEvent(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Instant.EPOCH);

    @Test
    void shouldExternalizeOnlyIntegrationEventsToTheirTopicKeyedByTenantAndAggregate() {
        EventExternalizationConfiguration configuration = MessagingAutoConfiguration.furniStoreEventExternalization(
                new MockEnvironment().withProperty("spring.application.name", "tenant-service"));

        assertThat(configuration.supports(event)).isTrue();
        assertThat(configuration.supports(new InternalEvent("x"))).isFalse();
        assertThat(configuration.determineTarget(event).getTarget()).isEqualTo("furnistore.sample.thing.v1");
        assertThat(configuration.determineTarget(event).getKey()).isEqualTo(event.tenantId() + ":" + event.aggregateId());
        assertThat(text(configuration.getHeadersFor(event).get("ce_source"))).isEqualTo("/furnistore/tenant-service");
    }

    @Test
    void shouldMapCloudEventAttributesToHeaders() {
        var headers = CloudEventHeaders.of(event, "/furnistore/x");
        assertThat(text(headers.get(CloudEventHeaders.ID))).isEqualTo(event.eventId().toString());
        assertThat(text(headers.get(CloudEventHeaders.TENANT_ID))).isEqualTo(event.tenantId().toString());
        assertThat(text(headers.get(CloudEventHeaders.TIME))).isEqualTo("1970-01-01T00:00:00Z");
        assertThat(text(headers.get(CloudEventHeaders.CONTENT_TYPE))).isEqualTo("application/json");
    }

    @Test
    void shouldResubmitOldIncompletePublicationsAndSurviveFailures() {
        FailedEventPublications publications = mock(FailedEventPublications.class);
        var properties = new MessagingProperties("/x", Duration.ofSeconds(30), Duration.ofMinutes(2),
                new MessagingProperties.Topics(3, 1),
                new MessagingProperties.Consumers(5, Duration.ofSeconds(1), Duration.ofSeconds(30)));
        var resubmitter = new IncompletePublicationResubmitter(publications, properties);

        resubmitter.resubmit();
        verify(publications).resubmit(org.mockito.ArgumentMatchers.argThat(options -> options.getMinAge().equals(Duration.ofMinutes(2))));

        doThrow(new IllegalStateException("db down")).when(publications).resubmit(org.mockito.ArgumentMatchers.any(ResubmissionOptions.class));
        resubmitter.resubmit(); // logged, not thrown

        assertThat(properties.topic("t").numPartitions()).isEqualTo(3);
    }

    private static String text(Object value) {
        return new String((byte[]) value, StandardCharsets.UTF_8);
    }
}
