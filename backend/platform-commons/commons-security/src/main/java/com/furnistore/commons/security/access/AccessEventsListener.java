package com.furnistore.commons.security.access;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.listener.MessageListener;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/**
 * Evicts cached access snapshots when tenant-service publishes an access change (role assignment,
 * role permissions, user deactivated) or a tenant change (status, plan, features). The cache TTL
 * stays as the safety net if an event is missed. Messages it cannot read are skipped: eviction is
 * an optimisation, never a security decision on its own.
 */
public class AccessEventsListener implements MessageListener<String, String> {

    /** Topics published by tenant-service (CLAUDE.md "Messaging"). */
    public static final String ACCESS_TOPIC = "furnistore.tenant.access.v1";
    public static final String TENANT_TOPIC = "furnistore.tenant.tenant.v1";

    private static final Logger log = LoggerFactory.getLogger(AccessEventsListener.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AccessSnapshotEvictor evictor;

    public AccessEventsListener(AccessSnapshotEvictor evictor) {
        this.evictor = evictor;
    }

    @Override
    public void onMessage(ConsumerRecord<String, String> record) {
        try {
            JsonNode body = JSON.readTree(record.value());
            UUID tenantId = UUID.fromString(body.path("tenantId").asString());
            String user = body.path("userId").asString(null);
            UUID userId = ACCESS_TOPIC.equals(record.topic()) && user != null ? UUID.fromString(user) : null;
            evictor.evict(tenantId, userId);
        } catch (RuntimeException e) {
            log.warn("Skipping unreadable event on {} at offset {}", record.topic(), record.offset());
        }
    }
}
