package com.furnistore.commons.data;

import org.flywaydb.core.Flyway;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;

/**
 * Runs the service's own migrations, then the platform migrations shipped in this library
 * ({@code classpath:db/platform}, e.g. {@code audit_log}) with their own history table
 * ({@value #HISTORY_TABLE}). Separate histories mean platform and service version numbers never
 * collide. A deployment migration job must run both the same way.
 */
public final class PlatformMigrations implements FlywayMigrationStrategy {

    public static final String LOCATION = "classpath:db/platform";
    public static final String HISTORY_TABLE = "flyway_platform_history";

    @Override
    public void migrate(Flyway serviceFlyway) {
        serviceFlyway.migrate();
        Flyway.configure(serviceFlyway.getConfiguration().getClassLoader())
                .configuration(serviceFlyway.getConfiguration())
                .locations(LOCATION)
                .table(HISTORY_TABLE)
                // The schema already holds the service's tables: start the platform history at 0.
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .load()
                .migrate();
    }
}
