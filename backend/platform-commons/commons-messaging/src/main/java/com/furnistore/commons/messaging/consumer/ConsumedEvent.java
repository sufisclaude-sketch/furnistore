package com.furnistore.commons.messaging.consumer;

import tools.jackson.databind.JsonNode;

import java.util.UUID;

/**
 * One integration event read from Kafka.
 *
 * @param eventId  CloudEvents {@code ce_id}
 * @param tenantId CloudEvents extension {@code ce_tenantid}
 * @param type     CloudEvents {@code ce_type}, e.g. {@code com.furnistore.tenant.tenant.changed.v1}
 * @param topic    the topic it was read from
 * @param body     the event's JSON body
 */
public record ConsumedEvent(UUID eventId, UUID tenantId, String type, String topic, JsonNode body) {
}
