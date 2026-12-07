package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;

import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import liquibase.integration.spring.SpringLiquibase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Handover PPR projection: live state, frozen revision, scoping and honest names. */
class HandoverPprViewServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-01T07:00:00Z");
    private final UUID department = UUID.randomUUID();
    private final UUID handover = UUID.randomUUID();
    private final HandoverService.Actor doctor = new HandoverService.Actor(1, "DOCTOR");
    private final HandoverService.Actor outsider = new HandoverService.Actor(99, "DOCTOR");

    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private HandoverPatientPprService ppr;
    private HandoverPprViewService view;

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
        tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        var core = new HandoverService(jdbc, tx, Clock.fixed(NOW, ZoneOffset.UTC),
                (id, revision, operation, actorId) -> {}, HandoverAuditFixture.silent());
        jdbc.update("INSERT INTO handover_department_members "
                + "(department_id, user_id, active, manages_assignments) VALUES (?, 1, TRUE, TRUE)", department);
        jdbc.update("INSERT INTO handover_departments "
                        + "(department_id, name, parent_name, mis_department_id, updated_at, updated_by) "
                        + "VALUES (?, 'Хірургія', NULL, 19, ?, 1)",
                department, Timestamp.from(NOW));
        jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, "
                        + "incoming_doctor_id, revision, version, status, created_at) "
                        + "VALUES (?, ?, ?, 1, 2, 1, 0, 'DRAFT', ?)",
                handover, department, LocalDate.of(2026, 12, 1), Timestamp.from(NOW));
        jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues) "
                + "VALUES (?, 1, 'Synthetic', TRUE)", handover);
        jdbc.update("INSERT INTO handover_patient_snapshots (id, handover_id, revision, episode_id, patient_id, "
                        + "department_id, hospitalization_id, episode_version, episode_status, ward, bed, "
                        + "inclusion_reason, content) VALUES (?, ?, 1, NULL, 101, ?, NULL, 0, 'MANUAL', "
                        + "NULL, NULL, 'MANUAL', '{}')",
                UUID.randomUUID(), handover, department);
        ppr = new HandoverPatientPprService(core, jdbc, tx, HandoverAuditFixture.silent());
        HandoverPrescriptionDirectory directory = new HandoverPrescriptionDirectory() {
            @Override
            public List<ListRef> listActiveByDepartment(long departmentId) {
                return List.of(new ListRef(UUID.randomUUID(), 101L, "Синтетичний Пацієнт", 19L, null,
                        "Листок", "Saved", 1, 1));
            }

            @Override
            public Optional<ListSnapshot> load(UUID listId) {
                return Optional.empty();
            }
        };
        view = new HandoverPprViewService(core, ppr, jdbc, tx, () -> directory);
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void liveViewReturnsCurrentStateAndResolvesNamesWithoutWriting() {
        insertState(101, true, "Поточний", 2);
        var live = view.view(doctor, handover, null);

        assertEquals(1, live.revision());
        assertFalse(live.frozen());
        assertNull(live.frozenAt());
        assertEquals(1, live.patients().size());
        var patient = live.patients().getFirst();
        assertEquals(101, patient.patientId());
        assertEquals("Синтетичний Пацієнт", patient.patientName());
        assertTrue(patient.active());
        assertEquals("Поточний", patient.comment());
        assertEquals(2, patient.version());

        assertEquals(404, failure(() -> view.view(outsider, handover, null)).status());
        assertEquals(404, failure(() -> view.view(doctor, handover, 9)).status());
        assertEquals(400, failure(() -> view.view(doctor, handover, 0)).status());
        assertEquals(400, failure(() -> view.view(doctor, null, null)).status());
        assertEquals(1, count("patient_ppr_state"));
        assertEquals(0, count("patient_ppr_events"));
    }

    @Test
    void frozenRevisionIgnoresChangesMadeAfterTheFreeze() {
        Instant frozenAt = NOW.minusSeconds(60);
        jdbc.update("UPDATE handover_revisions SET frozen_at = ? WHERE handover_id = ? AND revision = 1",
                Timestamp.from(frozenAt), handover);
        insertState(101, true, "Пізніший", 2);
        insertEventAt(101, 1, "SET", false, true, null, "Старий", frozenAt.minusSeconds(120));
        insertEventAt(101, 2, "EDIT", true, true, "Старий", "Пізніший", frozenAt.plusSeconds(60));

        var frozen = view.view(doctor, handover, 1);
        assertTrue(frozen.frozen());
        assertEquals(frozenAt, frozen.frozenAt());
        var patient = frozen.patients().getFirst();
        assertTrue(patient.active());
        assertEquals("Старий", patient.comment());
        assertEquals(1, patient.version());
        assertEquals(frozenAt.minusSeconds(120), patient.changedAt());
        assertEquals(1, patient.changedBy());
        assertEquals("DOCTOR", patient.changedByRole());
    }

    @Test
    void emptyRevisionAndUnavailableDirectoryStayHonest() {
        jdbc.update("DELETE FROM handover_patient_snapshots WHERE handover_id = ?", handover);
        assertTrue(view.view(doctor, handover, 1).patients().isEmpty());

        jdbc.update("INSERT INTO handover_patient_snapshots (id, handover_id, revision, episode_id, patient_id, "
                        + "department_id, hospitalization_id, episode_version, episode_status, ward, bed, "
                        + "inclusion_reason, content) VALUES (?, ?, 1, NULL, 101, ?, NULL, 0, 'MANUAL', "
                        + "NULL, NULL, 'MANUAL', '{}')",
                UUID.randomUUID(), handover, department);
        insertState(101, true, "Поточний", 1);
        var failingDirectory = new HandoverPprViewService(new HandoverService(jdbc, tx,
                Clock.fixed(NOW, ZoneOffset.UTC), (id, revision, operation, actorId) -> {}, HandoverAuditFixture.silent()), ppr, jdbc, tx,
                () -> new HandoverPrescriptionDirectory() {
                    @Override
                    public List<ListRef> listActiveByDepartment(long departmentId) {
                        throw new IllegalStateException("Synthetic directory outage");
                    }

                    @Override
                    public Optional<ListSnapshot> load(UUID listId) {
                        return Optional.empty();
                    }
                });
        assertNull(failingDirectory.view(doctor, handover, null).patients().getFirst().patientName());
    }

    private void insertState(long patientId, boolean active, String comment, long version) {
        jdbc.update("INSERT INTO patient_ppr_state (department_id, patient_id, active, comment, version, "
                        + "last_actor_id, last_actor_role, last_changed_at) VALUES (?, ?, ?, ?, ?, 1, 'DOCTOR', ?)",
                department, patientId, active, comment, version, Timestamp.from(NOW));
    }

    private void insertEventAt(long patientId, long version, String type, boolean oldActive, boolean newActive,
            String oldComment, String newComment, Instant occurredAt) {
        jdbc.update("INSERT INTO patient_ppr_events (id, department_id, patient_id, version, event_type, "
                        + "old_active, new_active, old_comment, new_comment, actor_id, actor_role, occurred_at, "
                        + "request_key, payload_hash) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, 'DOCTOR', ?, ?, ?)",
                UUID.randomUUID(), department, patientId, version, type, oldActive, newActive, oldComment,
                newComment, Timestamp.from(occurredAt), UUID.randomUUID(), "hash:" + UUID.randomUUID());
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private static HandoverFailure failure(Runnable action) {
        return assertThrows(HandoverFailure.class, action::run);
    }
}