package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import liquibase.integration.spring.SpringLiquibase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Patient PPR read model: batch scoping, explicit clear, immutable old/new history and constraints. */
class HandoverPatientPprServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-01T07:00:00Z");

    private final UUID department = UUID.randomUUID();
    private final HandoverService.Actor doctor = new HandoverService.Actor(1, "DOCTOR");
    private final HandoverService.Actor outsider = new HandoverService.Actor(99, "DOCTOR");
    private final HandoverService.Actor admin = new HandoverService.Actor(10, "ADMINISTRATOR");

    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private HandoverPatientPprService service;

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
        var core = new HandoverService(jdbc, tx, java.time.Clock.systemUTC(),
                (id, revision, operation, actorId) -> {});
        service = new HandoverPatientPprService(core, jdbc, tx);
        jdbc.update("INSERT INTO handover_department_members "
                        + "(department_id, user_id, active, manages_assignments) VALUES (?, 1, TRUE, TRUE)",
                department);
        jdbc.update("INSERT INTO handover_departments "
                        + "(department_id, name, parent_name, mis_department_id, updated_at, updated_by) "
                        + "VALUES (?, 'Хірургія', NULL, 19, ?, 1)",
                department, Timestamp.from(NOW));
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void batchOmitsNoDecisionAndDistinguishesExplicitClear() {
        insertState(101, true, "Під наглядом", 1);
        insertState(102, false, null, 2);
        var states = service.states(doctor, department, List.of(101L, 102L, 103L, 101L));

        assertEquals(2, states.size());
        var byPatient = states.stream().collect(Collectors.toMap(HandoverPatientPprService.State::patientId,
                state -> state));
        assertTrue(byPatient.get(101L).active());
        assertEquals("Під наглядом", byPatient.get(101L).comment());
        assertFalse(byPatient.get(102L).active());
        assertNull(byPatient.get(102L).comment());
        assertFalse(byPatient.containsKey(103L), "No decision must not be synthesized as a state");
        assertEquals(0, count("patient_ppr_events"));
        assertEquals(2, count("patient_ppr_state"));
    }

    @Test
    void historyPreservesOldAndNewCommentsInVersionOrder() {
        insertState(101, false, null, 3);
        insertEvent(101, 1, "SET", false, true, null, "Під наглядом");
        insertEvent(101, 2, "EDIT", true, true, "Під наглядом", "Під наглядом, контроль");
        insertEvent(101, 3, "CLEAR", true, false, "Під наглядом, контроль", null);

        var history = service.history(doctor, department, 101);
        assertEquals(List.of(1L, 2L, 3L),
                history.stream().map(HandoverPatientPprService.Event::version).toList());
        assertEquals(List.of("SET", "EDIT", "CLEAR"),
                history.stream().map(HandoverPatientPprService.Event::eventType).toList());
        assertEquals("Під наглядом", history.get(1).oldComment());
        assertEquals("Під наглядом, контроль", history.get(1).newComment());
        assertNull(history.get(2).newComment());
        assertTrue(service.history(doctor, department, 999).isEmpty());
    }

    @Test
    void readsAreScopedByIdAndValidateBatchInputs() {
        insertState(101, true, "Під наглядом", 1);

        assertEquals(404, failure(() -> service.states(outsider, department, List.of(101L))).status());
        assertEquals(404, failure(() -> service.history(outsider, department, 101)).status());
        assertEquals(400, failure(() -> service.states(doctor, null, List.of(101L))).status());
        assertEquals(400, failure(() -> service.states(doctor, department, null)).status());
        assertEquals(400, failure(() -> service.states(doctor, department, List.of(0L))).status());
        assertEquals(400, failure(() -> service.history(doctor, department, 0)).status());
        List<Long> tooMany = LongStream.rangeClosed(1, HandoverPatientPprService.MAX_BATCH + 1).boxed().toList();
        assertEquals(400, failure(() -> service.states(doctor, department, tooMany)).status());
        assertEquals(1, service.states(admin, department, List.of(101L)).size());
    }

    @Test
    void constraintsRejectCommentlessStateAndRewrittenHistory() {
        assertThrows(DataIntegrityViolationException.class, () -> insertState(201, true, null, 1));
        assertThrows(DataIntegrityViolationException.class, () -> insertState(201, true, "   ", 1));
        insertState(202, true, "Початковий текст", 1);
        insertEvent(202, 1, "SET", false, true, null, "Початковий текст");

        assertThrows(DataIntegrityViolationException.class,
                () -> insertEvent(202, 1, "EDIT", true, true, "Початковий текст", "Інший текст"));
        assertThrows(DataIntegrityViolationException.class,
                () -> insertEvent(202, 2, "EDIT", true, true, "Початковий текст", "   "));
        assertThrows(DataIntegrityViolationException.class,
                () -> insertEvent(202, 2, "CLEAR", true, false, null, null));
        assertThrows(DataIntegrityViolationException.class,
                () -> insertEvent(202, 2, "EDIT", false, true, "Початковий текст", "Новий текст"));

        UUID key = UUID.randomUUID();
        insertEventWithKey(202, 2, "EDIT", true, true, "Початковий текст", "Оновлено", key);
        assertThrows(DataIntegrityViolationException.class,
                () -> insertEventWithKey(202, 3, "CLEAR", true, false, "Оновлено", null, key));
    }

    private void insertState(long patientId, boolean active, String comment, long version) {
        jdbc.update("INSERT INTO patient_ppr_state (department_id, patient_id, active, comment, version, "
                        + "last_actor_id, last_actor_role, last_changed_at) VALUES (?, ?, ?, ?, ?, 1, 'DOCTOR', ?)",
                department, patientId, active, comment, version, Timestamp.from(NOW));
    }

    private void insertEvent(long patientId, long version, String type, boolean oldActive, boolean newActive,
            String oldComment, String newComment) {
        insertEventWithKey(patientId, version, type, oldActive, newActive, oldComment, newComment, UUID.randomUUID());
    }

    private void insertEventWithKey(long patientId, long version, String type, boolean oldActive, boolean newActive,
            String oldComment, String newComment, UUID requestKey) {
        jdbc.update("INSERT INTO patient_ppr_events (id, department_id, patient_id, version, event_type, "
                        + "old_active, new_active, old_comment, new_comment, actor_id, actor_role, occurred_at, "
                        + "request_key, payload_hash) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, 'DOCTOR', ?, ?, ?)",
                UUID.randomUUID(), department, patientId, version, type, oldActive, newActive, oldComment,
                newComment, Timestamp.from(NOW), requestKey, "hash:" + requestKey);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private static HandoverFailure failure(Runnable action) {
        return assertThrows(HandoverFailure.class, action::run);
    }
}