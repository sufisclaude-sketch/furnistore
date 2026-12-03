package com.furnistore.commons.data.it;

import com.furnistore.commons.data.audit.AuditTrail;
import com.furnistore.commons.security.TenantContext;
import com.furnistore.commons.test.FurniStorePostgres;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Cross-tenant isolation against real PostgreSQL 18, connected as the non-owner app role (CLAUDE.md
 * security rule 1). The pool has ONE connection, so every test also proves a pooled connection never
 * carries a previous tenant.
 */
@SpringBootTest(properties = {
        "spring.main.web-application-type=none",
        "spring.datasource.hikari.maximum-pool-size=1",
        "spring.jpa.hibernate.ddl-auto=validate"
})
class TenantIsolationIT {

    static final UUID TENANT_A = UUID.randomUUID();
    static final UUID TENANT_B = UUID.randomUUID();
    static final UUID USER_A = UUID.randomUUID();
    static final UUID USER_B = UUID.randomUUID();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        FurniStorePostgres.register(registry);
    }

    @Autowired
    IsolationProbeRepository probes;

    @Autowired
    EntityManager entityManager;

    @Autowired
    TransactionTemplate transaction;

    @Autowired
    DataSource dataSource;

    @Autowired
    AuditTrail auditTrail;

    @Nested
    class RowLevelSecurity {

        @Test
        void shouldOnlySeeOwnTenantsRows() {
            UUID a = as(TENANT_A, USER_A, () -> probes.save(new IsolationProbe("Riyadh showroom sofa", null)).getId());
            UUID b = as(TENANT_B, USER_B, () -> probes.save(new IsolationProbe("Pune warehouse bed", null)).getId());

            assertThat(as(TENANT_A, USER_A, () -> probes.findAllById(List.of(a, b))))
                    .extracting(IsolationProbe::getName).containsExactly("Riyadh showroom sofa");
            assertThat(as(TENANT_B, USER_B, () -> probes.findById(a))).isEmpty();
            assertThat(as(TENANT_B, USER_B, () -> nativeCount("select count(*) from isolation_probe where id = '" + a + "'")))
                    .as("native SQL is filtered by RLS too").isZero();
        }

        @Test
        void shouldNotUpdateOrDeleteAnotherTenantsRowsEvenWithNativeSql() {
            UUID a = as(TENANT_A, USER_A, () -> probes.save(new IsolationProbe("Dining set", null)).getId());

            int updated = as(TENANT_B, USER_B, () -> entityManager
                    .createNativeQuery("update isolation_probe set name = 'hacked' where id = :id")
                    .setParameter("id", a).executeUpdate());
            int deleted = as(TENANT_B, USER_B, () -> entityManager
                    .createNativeQuery("delete from isolation_probe where id = :id")
                    .setParameter("id", a).executeUpdate());

            assertThat(updated).isZero();
            assertThat(deleted).isZero();
            assertThat(as(TENANT_A, USER_A, () -> probes.findById(a)))
                    .get().extracting(IsolationProbe::getName).isEqualTo("Dining set");
        }

        @Test
        void shouldRejectWritingRowsForAnotherTenant() {
            assertThatThrownBy(() -> as(TENANT_B, USER_B, () -> entityManager.createNativeQuery("""
                            insert into isolation_probe (id, tenant_id, name, created_at, updated_at, version)
                            values (:id, :tenant, 'planted', now(), now(), 0)""")
                    .setParameter("id", UUID.randomUUID())
                    .setParameter("tenant", TENANT_A)
                    .executeUpdate()))
                    .hasStackTraceContaining("row-level security");
        }

        @Test
        void shouldSeeAndWriteNothingWithoutTenant() {
            as(TENANT_A, USER_A, () -> probes.save(new IsolationProbe("Wardrobe", null)));

            List<IsolationProbe> visible = transaction.execute(status -> probes.findAll());
            Integer count = transaction.execute(status -> nativeCount("select count(*) from isolation_probe"));
            assertThat(visible).isEmpty();
            assertThat(count).isZero();
            assertThatThrownBy(() -> transaction.execute(status -> probes.saveAndFlush(new IsolationProbe("orphan", null))))
                    .hasStackTraceContaining("row-level security");
        }

        @Test
        void shouldClearTenantBeforeConnectionReturnsToPool() throws Exception {
            as(TENANT_A, USER_A, () -> probes.save(new IsolationProbe("Bed frame", null)));

            // Pool size is 1: this is the very connection tenant A just used.
            try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
                try (ResultSet rs = statement.executeQuery("select coalesce(current_setting('app.tenant_id', true), '')")) {
                    rs.next();
                    assertThat(rs.getString(1)).isEmpty();
                }
                try (ResultSet rs = statement.executeQuery("select count(*) from isolation_probe")) {
                    rs.next();
                    assertThat(rs.getInt(1)).isZero();
                }
            }
        }
    }

    @Nested
    class AuditLog {

        @Test
        void shouldAuditCreateUpdateAndDeleteWithMaskedPii() {
            UUID id = as(TENANT_A, USER_A, () -> probes.save(new IsolationProbe("L-shape sofa", "+966500000001")).getId());
            as(TENANT_A, USER_A, () -> {
                IsolationProbe probe = probes.findById(id).orElseThrow();
                probe.rename("L-shape sofa, grey");
                probe.changePhone("+966500000002");
                return probe;
            });
            as(TENANT_A, USER_A, () -> {
                probes.deleteById(id);
                return null;
            });

            List<Map<String, Object>> rows = as(TENANT_A, USER_A, () -> auditRows(id));
            assertThat(rows).extracting(row -> row.get("action")).containsExactly("CREATE", "UPDATE", "DELETE");
            assertThat(rows).allSatisfy(row -> {
                assertThat(row.get("actor")).isEqualTo(USER_A.toString());
                assertThat(row.get("entity_type")).isEqualTo("IsolationProbe");
            });
            assertThat((String) rows.get(0).get("after_state"))
                    .contains("\"name\": \"L-shape sofa\"").contains("\"phone\": \"***\"").doesNotContain("+9665");
            assertThat((String) rows.get(1).get("before_state")).contains("\"name\": \"L-shape sofa\"");
            assertThat((String) rows.get(1).get("after_state"))
                    .contains("\"name\": \"L-shape sofa, grey\"").doesNotContain("+9665");
            assertThat(rows.get(2).get("after_state")).isNull();

            assertThat(as(TENANT_B, USER_B, () -> auditRows(id))).as("other tenant sees no audit rows").isEmpty();
        }

        @Test
        void shouldKeepAuditLogAppendOnly() {
            UUID id = as(TENANT_A, USER_A, () -> probes.save(new IsolationProbe("Cupboard", null)).getId());

            assertThatThrownBy(() -> as(TENANT_A, USER_A, () -> entityManager
                    .createNativeQuery("update audit_log set action = 'TAMPERED' where entity_id = :id")
                    .setParameter("id", id.toString()).executeUpdate()))
                    .hasStackTraceContaining("append-only");
            assertThatThrownBy(() -> as(TENANT_A, USER_A, () -> entityManager
                    .createNativeQuery("delete from audit_log where entity_id = :id")
                    .setParameter("id", id.toString()).executeUpdate()))
                    .hasStackTraceContaining("append-only");
        }

        @Test
        void shouldRecordBusinessActionsInsideTheTransaction() {
            UUID id = UUID.randomUUID();
            as(TENANT_A, USER_A, () -> {
                auditTrail.record("probe.approved", "IsolationProbe", id.toString(), Map.of("reason", "test"));
                return null;
            });

            List<Map<String, Object>> rows = as(TENANT_A, USER_A, () -> auditRows(id));
            assertThat(rows).singleElement().satisfies(row -> {
                assertThat(row.get("action")).isEqualTo("probe.approved");
                assertThat((String) row.get("details")).contains("\"reason\": \"test\"");
            });
            assertThatThrownBy(() -> TenantContext.runAs(context(TENANT_A, USER_A),
                    () -> auditTrail.record("outside.transaction", null, null, null)))
                    .isInstanceOf(IllegalTransactionStateException.class);
        }

        @Test
        void shouldFillAuditColumnsAndVersion() {
            IsolationProbe created = as(TENANT_A, USER_A, () -> probes.save(new IsolationProbe("Bookshelf", null)));
            IsolationProbe updated = as(TENANT_A, USER_A, () -> {
                IsolationProbe probe = probes.findById(created.getId()).orElseThrow();
                probe.rename("Bookshelf, oak");
                return probes.saveAndFlush(probe);
            });

            assertThat(created.getTenantId()).isEqualTo(TENANT_A);
            assertThat(created.getCreatedBy()).isEqualTo(USER_A);
            assertThat(created.getCreatedAt()).isNotNull();
            assertThat(created.getId().version()).as("UUIDv7").isEqualTo(7);
            assertThat(updated.getVersion()).isEqualTo(created.getVersion() + 1);
        }
    }

    private <T> T as(UUID tenantId, UUID userId, Supplier<T> work) {
        return TenantContext.callAs(context(tenantId, userId), () -> transaction.execute(status -> work.get()));
    }

    private static TenantContext context(UUID tenantId, UUID userId) {
        return new TenantContext(tenantId, userId, "tester", Set.of(), Set.of(), true, false, null);
    }

    private int nativeCount(String sql) {
        return ((Number) entityManager.createNativeQuery(sql).getSingleResult()).intValue();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> auditRows(UUID entityId) {
        List<Object[]> result = entityManager.createNativeQuery("""
                        select action, cast(actor_user_id as text), entity_type,
                               cast(before_state as text), cast(after_state as text), cast(details as text)
                        from audit_log where entity_id = :id order by id""")
                .setParameter("id", entityId.toString())
                .getResultList();
        return result.stream().map(row -> {
            Map<String, Object> map = new java.util.HashMap<>();
            map.put("action", row[0]);
            map.put("actor", row[1]);
            map.put("entity_type", row[2]);
            map.put("before_state", row[3]);
            map.put("after_state", row[4]);
            map.put("details", row[5]);
            return map;
        }).toList();
    }
}
