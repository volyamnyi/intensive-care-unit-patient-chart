package com.superhumans.shifthandover.config;


import com.superhumans.shifthandover.service.HandoverAuditFixture;
import static org.junit.jupiter.api.Assertions.*;

import com.superhumans.shifthandover.service.HandoverService;
import com.superhumans.shifthandover.service.ManualHandoverSourceGuard;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import liquibase.integration.spring.SpringLiquibase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Controlled previous-layout fixture; preserves valid epoch-zero progress without legacy updates. */
class HandoverRecipientUpgradeTest {
    @Test
    void previousValidAcknowledgementSurvivesExpandMigrationAndAllowsOriginalRecipientToAccept() throws Exception {
        JdbcDataSource raw = new JdbcDataSource();
        raw.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL");
        try (var ds = new SingleConnectionDataSource(raw.getConnection(), true)) {
            var migration = new SpringLiquibase();
            migration.setDataSource(ds);
            migration.setChangeLog("classpath:/db/handover/before-recipient-test.yaml");
            migration.afterPropertiesSet();
            JdbcTemplate jdbc = new JdbcTemplate(ds);
            UUID handover = UUID.randomUUID();
            UUID department = UUID.randomUUID();
            UUID source = UUID.randomUUID();
            UUID ack = UUID.randomUUID();
            Clock clock = Clock.fixed(Instant.parse("2026-11-27T06:00:00Z"), ZoneOffset.UTC);
            Timestamp time = Timestamp.from(clock.instant());
            jdbc.update("INSERT INTO handover_department_members (department_id, user_id, manages_assignments) "
                    + "VALUES (?, 1, TRUE), (?, 2, FALSE)", department, department);
            jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, incoming_doctor_id, "
                    + "revision, version, status, created_at) VALUES (?, ?, ?, 1, 2, 1, 3, 'AWAITING_ACCEPTANCE', ?)",
                    handover, department, LocalDate.of(2026, 11, 27), time);
            jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues) "
                    + "VALUES (?, 1, 'Synthetic previous empty handover', TRUE)", handover);
            jdbc.update("INSERT INTO handover_source_attestations (id, handover_id, revision, content_version, "
                    + "actor_id, reason, provenance, attested_at) VALUES (?, ?, 1, 0, 1, 'Manual', 'Synthetic manual review', ?)",
                    source, handover, time);
            jdbc.update("UPDATE handovers SET source_attestation_id = ? WHERE id = ?", source, handover);
            jdbc.update("UPDATE handover_revisions SET frozen_at = ?, source_attestation_id = ? "
                    + "WHERE handover_id = ? AND revision = 1", time, source, handover);
            jdbc.update("INSERT INTO handover_source_acknowledgements "
                    + "(id, handover_id, revision, attestation_id, actor_id, acknowledged_at) VALUES (?, ?, 1, ?, 2, ?)",
                    ack, handover, source, time);
            jdbc.update("INSERT INTO handover_confirmations (id, handover_id, revision, side, actor_id, actor_role, "
                    + "replaced_doctor_id, administrative, confirmed_at) VALUES (?, ?, 1, 'OUTGOING', 1, 'DOCTOR', 1, FALSE, ?)",
                    UUID.randomUUID(), handover, time);
            migration.setChangeLog("classpath:/db/handover/db.changelog-master.yaml");
            migration.afterPropertiesSet();
            migration.afterPropertiesSet();
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_acknowledgements WHERE id = ?", Integer.class, ack));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_recipient_source_acks "
                    + "WHERE id = ? AND assignment_epoch = 0 AND acknowledged_at = ?", Integer.class, ack, time));
            var core = new HandoverService(jdbc, new TransactionTemplate(new JdbcTransactionManager(ds)),
                    clock, new ManualHandoverSourceGuard(jdbc), HandoverAuditFixture.silent());
            var incoming = new HandoverService.Actor(2, "DOCTOR");
            var result = core.execute(incoming, handover, new HandoverService.Command(UUID.randomUUID(),
                    3, 1, "ACCEPT", null, false, true, false, null));
            assertEquals("COMPLETED", result.status());
            assertEquals(0, core.get(incoming, handover).assignmentEpoch());
            assertEquals(2, core.revision(incoming, handover, 1).confirmations().size());
        }
    }
}

