package com.furnistore.commons.messaging.it;

import com.furnistore.commons.messaging.consumer.ConsumedEvent;
import com.furnistore.commons.messaging.consumer.IntegrationEventConsumer;
import jakarta.persistence.EntityManager;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Test consumer: writes a row per handled event (inside the inbox transaction) and counts attempts.
 * Body {@code "fail": "always"} throws every time, {@code "fail": "once"} only on the first attempt.
 */
class ProbeConsumer implements IntegrationEventConsumer {

    static final String TOPIC = "furnistore.test.inbox.v1";

    private final EntityManager entityManager;
    private final Map<UUID, AtomicInteger> attempts = new ConcurrentHashMap<>();

    ProbeConsumer(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public String name() {
        return "probe";
    }

    @Override
    public Set<String> topics() {
        return Set.of(TOPIC);
    }

    @Override
    public void handle(ConsumedEvent event) {
        int attempt = attempts.computeIfAbsent(event.eventId(), id -> new AtomicInteger()).incrementAndGet();
        entityManager.createNativeQuery("insert into messaging_probe (id) values (?1)")
                .setParameter(1, event.eventId())
                .executeUpdate();
        String fail = event.body().path("fail").asString("");
        if ("always".equals(fail) || ("once".equals(fail) && attempt == 1)) {
            throw new IllegalStateException("Probe failure on attempt " + attempt);
        }
    }

    int attempts(UUID eventId) {
        AtomicInteger count = attempts.get(eventId);
        return count == null ? 0 : count.get();
    }
}
