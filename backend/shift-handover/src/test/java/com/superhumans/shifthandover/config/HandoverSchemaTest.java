package com.superhumans.shifthandover.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;

import com.superhumans.shifthandover.domain.AdministrativeConfirmationPolicy;
import com.superhumans.shifthandover.service.AdministrativeGrantService;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.Instant;
import java.util.UUID;
import liquibase.integration.spring.SpringLiquibase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/** Fast SQL/transaction tripwire, not proof of PostgreSQL production compatibility. */
class HandoverSchemaTest {
    @Test
    void migratesIdempotentlyAndRollsBackGrantWhenMandatoryAuditFails() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        // H2 check-expression caches can retain the DDL session; keep it alive.
        try (SingleConnectionDataSource connection = new SingleConnectionDataSource(ds.getConnection(), true)) {
        SpringLiquibase migration = new SpringLiquibase();
        migration.setDataSource(connection);
        migration.setChangeLog("classpath:/db/handover/db.changelog-master.yaml");
        migration.afterPropertiesSet();
        migration.afterPropertiesSet();
        JdbcTemplate jdbc = new JdbcTemplate(connection);
        assertEquals(54, jdbc.queryForObject("SELECT COUNT(*) FROM DATABASECHANGELOG", Integer.class));
        assertTrue(jdbc.queryForObject("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                + "WHERE TABLE_NAME = 'AUDIT_OUTBOX'", Integer.class) > 0);
        UUID bootstrapDepartment = UUID.randomUUID();
        jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, "
                        + "incoming_doctor_id, revision, version, status, created_at) VALUES "
                        + "(?, ?, DATE '2026-12-01', 1, 2, 1, 0, 'DRAFT', CURRENT_TIMESTAMP), "
                        + "(?, ?, DATE '2026-12-02', 1, 2, 1, 0, 'DRAFT', CURRENT_TIMESTAMP)",
                UUID.randomUUID(), bootstrapDepartment, UUID.randomUUID(), bootstrapDepartment);
        var bootstrap = new ClassPathResource("db/handover/023-handover-bootstrap.sql");
        ScriptUtils.executeSqlScript(connection.getConnection(), bootstrap);
        ScriptUtils.executeSqlScript(connection.getConnection(), bootstrap);
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM handover_department_members "
                + "WHERE department_id = ?", Integer.class, bootstrapDepartment));
        assertTrue(jdbc.queryForObject("SELECT manages_assignments FROM handover_department_members "
                + "WHERE department_id = ? AND user_id = 1", Boolean.class, bootstrapDepartment));
        TransactionTemplate tx = new TransactionTemplate(new JdbcTransactionManager(connection));
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.parse("2026-11-27T06:00:00Z"));
        assertThrows(RuntimeException.class, () -> tx.executeWithoutResult(status -> {
            insertGrant(jdbc, id, now);
            jdbc.update("INSERT INTO handover_authority_audit "
                    + "(id, grant_id, actor_id, action, reason, occurred_at) VALUES (?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID(), id, 1, "GRANTED", " ", now);
        }));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_administrative_grants", Integer.class));
        tx.executeWithoutResult(status -> {
            insertGrant(jdbc, id, now);
            jdbc.update("INSERT INTO handover_authority_audit "
                    + "(id, grant_id, actor_id, action, reason, occurred_at) VALUES (?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID(), id, 1, "GRANTED", "Explicit synthetic authorization", now);
        });
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_authority_audit", Integer.class));
        assertThrows(RuntimeException.class, () -> jdbc.update(
                "UPDATE handover_administrative_grants SET revoked_at = ? WHERE id = ?", now, id));

        Clock clock = Clock.fixed(now.toInstant(), ZoneOffset.UTC);
        AdministrativeGrantService service = new AdministrativeGrantService(jdbc, tx, clock);
        var admin = AdministrativeConfirmationPolicy.Role.ADMINISTRATOR;
        UUID department = UUID.randomUUID();
        UUID granted = service.grant(1, admin, 3, department, clock.instant(),
                clock.instant().plusSeconds(60), "Approved synthetic grant");
        assertTrue(service.permits(3, admin, department, null));
        assertFalse(service.permits(4, admin, department, null));
        assertFalse(service.permits(3, admin, UUID.randomUUID(), null));
        assertThrows(SecurityException.class, () -> service.grant(3,
                AdministrativeConfirmationPolicy.Role.HEAD_OF_DEPARTMENT,
                4, department, clock.instant(), clock.instant().plusSeconds(60), "Not authorized"));
        assertThrows(IllegalArgumentException.class,
                () -> service.revoke(1, admin, granted, 0, " "));
        assertThrows(IllegalStateException.class,
                () -> service.revoke(1, admin, granted, 1, "Stale version"));
        assertTrue(service.permits(3, admin, department, null));

        JdbcTemplate failingAudit = spy(jdbc);
        doThrow(new IllegalStateException("Synthetic audit failure")).when(failingAudit)
                .update(startsWith("INSERT INTO handover_authority_audit"), any(Object[].class));
        AdministrativeGrantService broken = new AdministrativeGrantService(failingAudit, tx, clock);
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM handover_administrative_grants", Integer.class);
        assertThrows(IllegalStateException.class, () -> broken.grant(1, admin, 5, department,
                clock.instant(), clock.instant().plusSeconds(60), "Must roll back"));
        assertEquals(before, jdbc.queryForObject("SELECT COUNT(*) FROM handover_administrative_grants", Integer.class));
        assertThrows(IllegalStateException.class, () -> broken.revoke(1, admin, granted, 0, "Must roll back"));
        assertTrue(service.permits(3, admin, department, null));
        service.revoke(1, admin, granted, 0, "Explicit revocation");
        assertFalse(service.permits(3, admin, department, null));
        assertThrows(IllegalStateException.class, () -> service.revoke(1, admin, granted, 0, "Duplicate"));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM handover_authority_audit WHERE grant_id = ?",
                Integer.class, granted));
        }
    }

    private void insertGrant(JdbcTemplate jdbc, UUID id, Timestamp now) {
        jdbc.update("INSERT INTO handover_administrative_grants "
                + "(id, user_id, department_id, valid_from, valid_until, granted_by, grant_reason, granted_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)", id, 2, UUID.randomUUID(), now,
                Timestamp.from(now.toInstant().plusSeconds(3600)), 1, "Explicit synthetic authorization", now);
    }
}
