package com.furnistore.commons.data.audit;

import com.furnistore.commons.security.TenantContext;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;

/**
 * Records business actions that are not plain entity changes, e.g. {@code adjustment.approved},
 * {@code invoice.voided}, {@code discount.approved}. Must run inside the business transaction of a
 * tenant request, so the audit row commits or rolls back together with the change.
 */
public class AuditTrail {

    private final DataSource dataSource;

    public AuditTrail(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * @param action     dotted verb, e.g. {@code adjustment.approved}
     * @param entityType affected aggregate, e.g. {@code StockAdjustment}
     * @param entityId   its id
     * @param details    extra facts (never PII, never secrets)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String action, @Nullable String entityType, @Nullable String entityId,
                       @Nullable Map<String, Object> details) {
        TenantContext context = TenantContext.require();
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            AuditWriter.write(connection, context.tenantId(), action, entityType, entityId, null, null, details);
        } catch (SQLException e) {
            throw new IllegalStateException("Could not write audit record for " + action, e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }
}
