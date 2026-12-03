package com.furnistore.commons.data.tenancy;

import org.hibernate.engine.jdbc.connections.spi.MultiTenantConnectionProvider;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

/**
 * Gives Hibernate connections that carry the tenant for PostgreSQL Row-Level Security (ADR-0001).
 *
 * <p>On acquire it runs {@code set_config('app.tenant_id', <tenant>, false)}; on release it clears the
 * setting before the connection goes back to the pool, so a pooled connection never carries a
 * previous tenant. {@link TenantIdentifierResolver#NO_TENANT} leaves the setting empty: RLS policies
 * then match no rows and reject every insert.
 */
public class TenantConnectionProvider implements MultiTenantConnectionProvider<UUID> {

    static final String SET_TENANT = "select set_config('app.tenant_id', ?, false)";

    private final transient DataSource dataSource;

    public TenantConnectionProvider(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public Connection getAnyConnection() throws SQLException {
        return dataSource.getConnection();
    }

    @Override
    public void releaseAnyConnection(Connection connection) throws SQLException {
        connection.close();
    }

    @Override
    public Connection getConnection(UUID tenantId) throws SQLException {
        Connection connection = getAnyConnection();
        try {
            setTenant(connection, TenantIdentifierResolver.NO_TENANT.equals(tenantId) ? "" : tenantId.toString());
            return connection;
        } catch (SQLException | RuntimeException e) {
            connection.close();
            throw e;
        }
    }

    @Override
    public void releaseConnection(UUID tenantId, Connection connection) throws SQLException {
        try {
            if (!connection.isClosed()) {
                setTenant(connection, "");
            }
        } finally {
            connection.close();
        }
    }

    @Override
    public boolean supportsAggressiveRelease() {
        return false;
    }

    @Override
    public boolean isUnwrappableAs(Class<?> type) {
        return type.isInstance(this);
    }

    @Override
    public <T> T unwrap(Class<T> type) {
        if (type.isInstance(this)) {
            return type.cast(this);
        }
        throw new IllegalArgumentException("Cannot unwrap to " + type);
    }

    private static void setTenant(Connection connection, String value) throws SQLException {
        // set_config only changes the session setting; it must not start or end a transaction.
        try (PreparedStatement statement = connection.prepareStatement(SET_TENANT)) {
            statement.setString(1, value);
            statement.execute();
        }
    }
}
