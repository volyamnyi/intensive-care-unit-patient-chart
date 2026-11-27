package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import liquibase.integration.spring.SpringLiquibase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class HandoverExtendedSourceTaskTest {
    private static final Instant NOW = Instant.parse("2026-11-27T06:00:00Z");
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private HandoverService core;
    private HandoverSourceEventService sources;
    private HandoverTaskService tasks;
    private UUID handover;
    private UUID department;
    private HandoverService.Actor actor = new HandoverService.Actor(1, "DOCTOR");

    @BeforeEach
    void setup() throws Exception {
        JdbcDataSource raw = new JdbcDataSource();
        raw.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL");
        ds = new SingleConnectionDataSource(raw.getConnection(), true);
        var migration = new SpringLiquibase();
        migration.setDataSource(ds);
        migration.setChangeLog("classpath:/db/handover/db.changelog-master.yaml");
        migration.afterPropertiesSet();
        jdbc = new JdbcTemplate(ds);
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        core = new HandoverService(jdbc, tx, clock, new ManualHandoverSourceGuard(jdbc, () -> null));
        sources = new HandoverSourceEventService(core, jdbc, tx, clock);
        tasks = new HandoverTaskService(core, jdbc, tx, clock);
        handover = UUID.randomUUID();
        department = UUID.randomUUID();
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active) VALUES (?, 1, TRUE)", department);
        jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, incoming_doctor_id, revision, "
                        + "version, status, created_at) VALUES (?, ?, ?, 1, 2, 1, 0, 'DRAFT', ?)", handover, department,
                LocalDate.of(2026, 11, 27), Timestamp.from(NOW));
        jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues) VALUES (?, 1, 'Synthetic', TRUE)", handover);
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void sourceRedeliveryIsIdempotentAndActualScopeRequired() {
        var event = new HandoverSourceEventService.SourceEvent(handover, null, null, "synthetic", "event-1", "source-1", 4,
                "CHANGED", NOW.minusSeconds(10), null, "Synthetic source", null, null, null, false, "RECEIVED", "{}");
        var first = sources.ingest(actor, event);
        var duplicate = sources.ingest(actor, event);
        assertEquals(first.id(), duplicate.id());
        assertTrue(duplicate.duplicate());
        assertFalse(first.duplicate());
        assertTrue(first.late());
        assertEquals(1, sources.list(actor, handover).size());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_events", Integer.class));
        assertEquals(404, assertThrows(HandoverFailure.class, () -> sources.ingest(
                new HandoverService.Actor(99, "DOCTOR"), event)).status());
    }

    @Test
    void stableTaskIdentityDoesNotRewriteSnapshotOrAutoCompleteHandover() {
        UUID taskId = UUID.randomUUID();
        var created = tasks.create(actor, handover, 1, new HandoverTaskService.TaskCreate(taskId, null, null,
                "synthetic", "Synthetic follow-up", NOW.plusSeconds(60), null, "DOCTOR", "SCHEDULED", null, null));
        assertEquals(taskId, created.taskId());
        assertEquals(0, created.version());
        var updated = tasks.update(actor, taskId, new HandoverTaskService.TaskUpdate(0, "IN_PROGRESS", null, "DOCTOR", null, null));
        assertEquals(1, updated.version());
        assertEquals("DRAFT", core.get(actor, handover).handover().status());
        assertEquals(1, tasks.openTasks(actor, handover, 1).size());
        assertEquals(409, assertThrows(HandoverFailure.class, () -> tasks.update(actor, taskId,
                new HandoverTaskService.TaskUpdate(0, "COMPLETED", null, "DOCTOR", null, null))).status());
    }
}
