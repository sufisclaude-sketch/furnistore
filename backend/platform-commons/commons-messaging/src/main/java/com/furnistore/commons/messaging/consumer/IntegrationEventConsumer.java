package com.furnistore.commons.messaging.consumer;

import java.util.Set;

/**
 * Consumes integration events of other services. Declare one as a Spring bean and commons-messaging
 * runs it (ADR-0003):
 * <ul>
 *   <li>consumer group {@code <spring.application.name>.<name>}, starting at the earliest offset, so a
 *       new consumer reads the whole (compacted) state topic;</li>
 *   <li>each event is handled once per consumer: the inbox ({@code processed_event}) records its
 *       {@code ce_id} in the same transaction as the handler's changes, redeliveries are skipped;</li>
 *   <li>the handler runs inside a transaction under {@code TenantContext.system(tenantId, service)}
 *       for the event's tenant ({@code ce_tenantid}), so Row-Level Security and audit apply;</li>
 *   <li>a failing handler is retried with backoff, then the record goes to
 *       {@code <topic>.<group>.dlt}; an unreadable record goes there at once.</li>
 * </ul>
 */
public interface IntegrationEventConsumer {

    /** Stable, unique within the service, e.g. {@code tenant-projection}. Part of the group id and inbox key. */
    String name();

    /** Topics to read, e.g. {@code furnistore.tenant.tenant.v1}. */
    Set<String> topics();

    /** Handles one event. Throw to roll back and retry. */
    void handle(ConsumedEvent event);
}
