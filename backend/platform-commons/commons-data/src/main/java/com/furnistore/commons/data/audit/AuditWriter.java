package com.furnistore.commons.data.audit;

import com.furnistore.commons.security.TenantContext;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Map;
import java.util.UUID;

/**
 * Inserts one {@code audit_log} row on the given connection, i.e. inside the caller's transaction and
 * under its tenant setting, so Row-Level Security checks the row like any other.
 */
final class AuditWriter {

    private static final String INSERT = """
            insert into audit_log (tenant_id, actor_user_id, actor_type, action, entity_type, entity_id,
                                   branch_id, before_state, after_state, details, trace_id)
            values (?, ?, ?, ?, ?, ?, ?, cast(? as jsonb), cast(? as jsonb), cast(? as jsonb), ?)
            """;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private AuditWriter() {
    }

    static void write(Connection connection, UUID tenantId, String action, @Nullable String entityType,
                      @Nullable String entityId, @Nullable Map<String, Object> before,
                      @Nullable Map<String, Object> after, @Nullable Map<String, Object> details) throws SQLException {
        TenantContext context = TenantContext.current().orElse(null);
        try (PreparedStatement statement = connection.prepareStatement(INSERT)) {
            statement.setObject(1, tenantId);
            if (context != null && !context.isSystem()) {
                statement.setObject(2, context.userId());
                statement.setString(3, "USER");
            } else {
                statement.setNull(2, Types.OTHER);
                statement.setString(3, "SYSTEM");
            }
            statement.setString(4, action);
            statement.setString(5, entityType);
            statement.setString(6, entityId);
            if (context != null && context.branchId() != null) {
                statement.setObject(7, context.branchId());
            } else {
                statement.setNull(7, Types.OTHER);
            }
            statement.setString(8, before == null ? null : JSON.writeValueAsString(before));
            statement.setString(9, after == null ? null : JSON.writeValueAsString(after));
            statement.setString(10, details == null ? null : JSON.writeValueAsString(details));
            statement.setString(11, MDC.get("traceId"));
            statement.executeUpdate();
        }
    }
}
