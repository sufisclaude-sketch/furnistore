package com.furnistore.commons.test;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * One PostgreSQL 18 container per test JVM, with the production role model: Flyway connects as
 * {@value #MIGRATOR_USER} (owner), the application as {@value #APP_USER} (non-owner, no BYPASSRLS).
 * Testing as the superuser would hide Row-Level Security bugs, because superusers bypass RLS.
 *
 * <pre>
 * &#64;DynamicPropertySource
 * static void database(DynamicPropertyRegistry registry) { FurniStorePostgres.register(registry); }
 * </pre>
 */
public final class FurniStorePostgres {

    public static final String MIGRATOR_USER = "svc_migrator";
    public static final String APP_USER = "svc_app";
    static final String MIGRATOR_PASSWORD = "migrator-test-pw";
    static final String APP_PASSWORD = "app-test-pw";

    private static final PostgreSQLContainer CONTAINER =
            new PostgreSQLContainer(DockerImageName.parse(TestImages.POSTGRES))
                    .withInitScript("furnistore-postgres-roles.sql");

    static {
        CONTAINER.start();
    }

    private FurniStorePostgres() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", CONTAINER::getJdbcUrl);
        registry.add("spring.datasource.username", () -> APP_USER);
        registry.add("spring.datasource.password", () -> APP_PASSWORD);
        registry.add("spring.flyway.user", () -> MIGRATOR_USER);
        registry.add("spring.flyway.password", () -> MIGRATOR_PASSWORD);
    }

    /** A connection as the superuser, for test set-up and catalog checks only. */
    public static Connection superuserConnection() throws SQLException {
        return DriverManager.getConnection(CONTAINER.getJdbcUrl(), CONTAINER.getUsername(), CONTAINER.getPassword());
    }

    /** A connection as the application role, exactly as the service connects. */
    public static Connection appConnection() throws SQLException {
        return DriverManager.getConnection(CONTAINER.getJdbcUrl(), APP_USER, APP_PASSWORD);
    }
}
