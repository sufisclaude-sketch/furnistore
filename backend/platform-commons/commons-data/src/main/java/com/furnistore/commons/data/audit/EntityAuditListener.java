package com.furnistore.commons.data.audit;

import com.furnistore.commons.data.TenantScopedEntity;
import org.hibernate.collection.spi.PersistentCollection;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.event.spi.PostDeleteEvent;
import org.hibernate.event.spi.PostDeleteEventListener;
import org.hibernate.event.spi.PostInsertEvent;
import org.hibernate.event.spi.PostInsertEventListener;
import org.hibernate.event.spi.PostUpdateEvent;
import org.hibernate.event.spi.PostUpdateEventListener;
import org.hibernate.persister.entity.EntityPersister;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Field;
import java.time.temporal.Temporal;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Writes an {@code audit_log} row for every insert, update and delete of a {@link TenantScopedEntity}
 * (unless {@link AuditExcluded}), in the same transaction: entity type and id, actor, branch, trace,
 * and the before/after values of the changed fields. {@link AuditMasked} fields show {@code "***"};
 * collections and bookkeeping columns are left out.
 */
public class EntityAuditListener implements PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {

    static final String MASK = "***";
    private static final Set<String> SKIPPED = Set.of("tenantId", "createdAt", "createdBy", "updatedAt", "updatedBy", "version");

    private final Map<Class<?>, Set<String>> maskedFields = new ConcurrentHashMap<>();

    @Override
    public void onPostInsert(PostInsertEvent event) {
        if (audited(event.getEntity())) {
            write(event.getSession(), (TenantScopedEntity) event.getEntity(), "CREATE",
                    null, snapshot(event.getPersister(), event.getEntity(), event.getState(), null));
        }
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        if (!audited(event.getEntity()) || event.getOldState() == null) {
            return;
        }
        Set<Integer> dirty = new HashSet<>();
        int[] dirtyProperties = event.getDirtyProperties();
        if (dirtyProperties != null) {
            for (int index : dirtyProperties) {
                dirty.add(index);
            }
        }
        Map<String, Object> before = snapshot(event.getPersister(), event.getEntity(), event.getOldState(), dirty);
        Map<String, Object> after = snapshot(event.getPersister(), event.getEntity(), event.getState(), dirty);
        if (!after.isEmpty()) {
            write(event.getSession(), (TenantScopedEntity) event.getEntity(), "UPDATE", before, after);
        }
    }

    @Override
    public void onPostDelete(PostDeleteEvent event) {
        if (audited(event.getEntity())) {
            write(event.getSession(), (TenantScopedEntity) event.getEntity(), "DELETE",
                    snapshot(event.getPersister(), event.getEntity(), event.getDeletedState(), null), null);
        }
    }

    @Override
    public boolean requiresPostCommitHandling(EntityPersister persister) {
        return false;
    }

    private static boolean audited(Object entity) {
        return entity instanceof TenantScopedEntity && !entity.getClass().isAnnotationPresent(AuditExcluded.class);
    }

    private void write(SharedSessionContractImplementor session, TenantScopedEntity entity, String action,
                       @Nullable Map<String, Object> before, @Nullable Map<String, Object> after) {
        UUID tenantId = entity.getTenantId();
        if (tenantId == null) {
            throw new IllegalStateException("Audited entity without tenant: " + entity.getClass().getName());
        }
        String entityId = entity.getId() == null ? null : entity.getId().toString();
        try {
            // The session's own connection: same transaction and same tenant setting as the change.
            AuditWriter.write(session.getJdbcCoordinator().getLogicalConnection().getPhysicalConnection(),
                    tenantId, action, entity.getClass().getSimpleName(), entityId, before, after, null);
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException("Could not write audit record for " + entity.getClass().getSimpleName(), e);
        }
    }

    private Map<String, Object> snapshot(EntityPersister persister, Object entity, Object[] state,
                                         @Nullable Set<Integer> onlyIndexes) {
        String[] names = persister.getPropertyNames();
        Set<String> masked = maskedFields.computeIfAbsent(entity.getClass(), EntityAuditListener::findMaskedFields);
        Map<String, Object> values = new LinkedHashMap<>();
        for (int i = 0; i < names.length; i++) {
            if ((onlyIndexes != null && !onlyIndexes.contains(i)) || SKIPPED.contains(names[i])) {
                continue;
            }
            Object value = state[i];
            if (value instanceof PersistentCollection<?> || value instanceof Collection<?> || value instanceof Map<?, ?>) {
                continue;
            }
            values.put(names[i], masked.contains(names[i]) && value != null ? MASK : jsonFriendly(value));
        }
        return values;
    }

    private static @Nullable Object jsonFriendly(@Nullable Object value) {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        if (value instanceof TenantScopedEntity reference) {
            return reference.getId() == null ? null : reference.getId().toString();
        }
        if (value instanceof Enum<?> constant) {
            return constant.name();
        }
        if (value instanceof UUID || value instanceof Temporal) {
            return value.toString();
        }
        return value; // records and value objects (e.g. Money) serialize as JSON objects
    }

    private static Set<String> findMaskedFields(Class<?> type) {
        Set<String> result = new HashSet<>();
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (field.isAnnotationPresent(AuditMasked.class)) {
                    result.add(field.getName());
                }
            }
        }
        return Set.copyOf(result);
    }
}
