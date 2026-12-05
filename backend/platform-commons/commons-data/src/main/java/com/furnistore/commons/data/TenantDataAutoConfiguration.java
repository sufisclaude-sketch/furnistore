package com.furnistore.commons.data;

import com.furnistore.commons.data.audit.AuditIntegrator;
import com.furnistore.commons.data.audit.AuditTrail;
import com.furnistore.commons.data.audit.EntityAuditListener;
import com.furnistore.commons.data.tenancy.TenantConnectionProvider;
import com.furnistore.commons.data.tenancy.TenantIdentifierResolver;
import com.furnistore.commons.data.web.DataProblemHandlers;
import com.furnistore.commons.security.TenantContext;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.jpa.boot.spi.IntegratorProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Tenant-aware persistence for every service (ADR-0001):
 * Hibernate gets the tenant from {@link TenantContext}, connections carry it for Row-Level Security,
 * entity changes are audited, auditing columns are filled, and platform migrations run after the
 * service's own. Services must not declare {@code @EnableJpaAuditing} themselves.
 */
@AutoConfiguration(beforeName = "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration",
        afterName = "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration")
@ConditionalOnClass({AvailableSettings.class, FlywayMigrationStrategy.class})
@ConditionalOnBean(DataSource.class)
@EnableJpaAuditing(auditorAwareRef = "furniStoreAuditorAware", dateTimeProviderRef = "furniStoreAuditDateTimeProvider")
public class TenantDataAutoConfiguration {

    @Bean
    TenantIdentifierResolver tenantIdentifierResolver() {
        return new TenantIdentifierResolver();
    }

    @Bean
    EntityAuditListener entityAuditListener() {
        return new EntityAuditListener();
    }

    @Bean
    HibernatePropertiesCustomizer furniStoreTenancyHibernateProperties(DataSource dataSource,
                                                                      TenantIdentifierResolver resolver,
                                                                      EntityAuditListener auditListener) {
        return properties -> {
            properties.put(AvailableSettings.MULTI_TENANT_CONNECTION_PROVIDER, new TenantConnectionProvider(dataSource));
            properties.put(AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, resolver);
            properties.put("hibernate.integrator_provider",
                    (IntegratorProvider) () -> List.of(new AuditIntegrator(auditListener)));
        };
    }

    @Bean
    AuditTrail auditTrail(DataSource dataSource) {
        return new AuditTrail(dataSource);
    }

    @Bean("furniStoreAuditorAware")
    AuditorAware<UUID> furniStoreAuditorAware() {
        return () -> TenantContext.current().map(TenantContext::userId);
    }

    @Bean("furniStoreAuditDateTimeProvider")
    DateTimeProvider furniStoreAuditDateTimeProvider() {
        return () -> Optional.of(Instant.now());
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    DataProblemHandlers dataProblemHandlers() {
        return new DataProblemHandlers();
    }

    @Bean
    @ConditionalOnMissingBean
    FlywayMigrationStrategy platformMigrations() {
        return new PlatformMigrations();
    }
}
