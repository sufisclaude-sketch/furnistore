package com.furnistore.commons.messaging;

import java.time.Instant;
import java.util.UUID;

/**
 * An event other services may consume. Publish it with Spring's {@code ApplicationEventPublisher}
 * <em>inside</em> the business transaction: the event publication registry stores it in the same
 * transaction (outbox) and sends it to Kafka after commit, retrying until Kafka accepts it.
 *
 * <p>On Kafka: topic {@link #topic()}, key {@code <tenantId>:<aggregateId>} (per-aggregate ordering),
 * JSON body = the record's components, CloudEvents 1.0 binary-mode headers ({@code ce_id} =
 * {@link #eventId()}, {@code ce_type} = {@link #type()}, {@code ce_tenantid}, ...). Consumers must be
 * idempotent on {@code ce_id}: delivery is at least once.
 *
 * <p>Events are part of the public contract: add fields, never remove or rename; breaking changes
 * get a new topic version.
 */
public interface IntegrationEvent {

    /** Unique, stable across redeliveries (UUIDv7). */
    UUID eventId();

    UUID tenantId();

    /** Id of the aggregate the event is about (Kafka key suffix, CloudEvents subject). */
    UUID aggregateId();

    Instant occurredAt();

    /** {@code furnistore.<service>.<aggregate>.v<major>}. */
    String topic();

    /** CloudEvents type, e.g. {@code com.furnistore.tenant.branch.changed.v1}. */
    String type();

    /** Kafka record key. */
    default String key() {
        return tenantId() + ":" + aggregateId();
    }
}
