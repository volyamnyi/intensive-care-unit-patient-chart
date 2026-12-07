package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.superhumans.mis.MisService;
import com.superhumans.mis.dto.PatientDTO;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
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
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final java.util.List<com.superhumans.audit.AuditEvent> events = new java.util.ArrayList<>();
    private final UUID department = UUID.randomUUID();
    private final HandoverService.Actor doctor = new HandoverService.Actor(1, "DOCTOR");
    private final HandoverService.Actor incomingDoctor = new HandoverService.Actor(2, "DOCTOR");
    private final HandoverService.Actor hod = new HandoverService.Actor(7, "HEAD_OF_DEPARTMENT");
    private final HandoverService.Actor outsider = new HandoverService.Actor(99, "DOCTOR");
    private final HandoverService.Actor admin = new HandoverService.Actor(10, "ADMINISTRATOR");

    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private HandoverService core;
    private HandoverPatientPprService service;
    private HandoverPatientPprService commandService;
    private HandoverDutyService duty;
    private MisService mis;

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
        core = new HandoverService(jdbc, tx, clock,
                (id, revision, operation, actorId) -> {}, HandoverAuditFixture.silent());
        service = new HandoverPatientPprService(core, jdbc, tx, HandoverAuditFixture.silent());
        duty = new HandoverDutyService(core, jdbc, tx, clock, id -> false,
                new HandoverAudit(new com.superhumans.audit.AuditEventFactory(), event -> {}, clock));
        mis = mock(MisService.class);
        when(mis.getPatient(anyLong())).thenReturn(Optional.of(PatientDTO.builder()
                .id(101L).departmentId(19L).build()));
        commandService = new HandoverPatientPprService(core, jdbc, tx, duty, mis, clock,
                HandoverAuditFixture.recording(events));
        jdbc.update("INSERT INTO handover_department_members "
                        + "(department_id, user_id, active, manages_assignments) "
                        + "VALUES (?, 1, TRUE, TRUE), (?, 2, TRUE, FALSE)",
                department, department);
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

    @Test
    void pprChangeEmitsOneEventAndReplayDoesNotDuplicate() {
        var set = new HandoverPatientPprService.Change("SET", "Під наглядом", 0, UUID.randomUUID());
        commandService.change(hod, department, 101, set);
        commandService.change(hod, department, 101, set);

        assertEquals(1, events.size());
        assertEquals("handover.patient_ppr.change", events.getFirst().action());
        assertEquals("PatientPprEvent", events.getFirst().relatedEntities().getFirst().entityType());
    }

    @Test
    void commandRequiresDutyAcceptanceOrHeadRole() {
        var set = new HandoverPatientPprService.Change("SET", "Під наглядом", 0, UUID.randomUUID());
        assertEquals(HandoverPatientPprService.NOT_ON_DUTY,
                commandService.roster(doctor, department, List.of(101L)).blockedReason());
        assertFalse(commandService.roster(doctor, department, List.of(101L)).canChangePpr());
        assertEquals(403, failure(() -> commandService.change(doctor, department, 101, set)).status());

        core.create(doctor, department, TODAY, 1, 2);
        duty.confirm(doctor, department, TODAY, HandoverDutyService.OUTGOING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0));
        duty.confirm(incomingDoctor, department, TODAY, HandoverDutyService.INCOMING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0));

        var accepted = commandService.change(incomingDoctor, department, 101, set);
        assertTrue(accepted.active());
        assertEquals(1, accepted.version());
        assertTrue(commandService.roster(incomingDoctor, department, List.of(101L)).canChangePpr());
        assertEquals(403, failure(() -> commandService.change(admin, department, 101,
                new HandoverPatientPprService.Change("EDIT", "Адмін", 1, UUID.randomUUID()))).status());
        assertFalse(commandService.roster(admin, department, List.of(101L)).canChangePpr());
        assertEquals(HandoverPatientPprService.ROLE_BLOCKED,
                commandService.roster(admin, department, List.of(101L)).blockedReason());
        assertEquals(2, commandService.change(hod, department, 101,
                new HandoverPatientPprService.Change("EDIT", "Завідувач уточнив", 1, UUID.randomUUID())).version());
    }

    @Test
    void setEditClearPreserveDiffAndNoOpEditDoesNotVersion() {
        var set = commandService.change(hod, department, 101,
                new HandoverPatientPprService.Change("SET", "A", 0, UUID.randomUUID()));
        assertEquals(1, set.version());
        assertTrue(set.active());
        assertEquals(422, failure(() -> commandService.change(hod, department, 101,
                new HandoverPatientPprService.Change("SET", "A2", 1, UUID.randomUUID()))).status());

        var edit = commandService.change(hod, department, 101,
                new HandoverPatientPprService.Change("EDIT", "B", 1, UUID.randomUUID()));
        assertEquals(2, edit.version());
        assertEquals(2, commandService.change(hod, department, 101,
                new HandoverPatientPprService.Change("EDIT", "B", 2, UUID.randomUUID())).version());

        var cleared = commandService.change(hod, department, 101,
                new HandoverPatientPprService.Change("CLEAR", null, 2, UUID.randomUUID()));
        assertEquals(3, cleared.version());
        assertFalse(cleared.active());
        assertNull(cleared.comment());
        assertEquals(422, failure(() -> commandService.change(hod, department, 101,
                new HandoverPatientPprService.Change("CLEAR", null, 3, UUID.randomUUID()))).status());
        assertEquals(422, failure(() -> commandService.change(hod, department, 101,
                new HandoverPatientPprService.Change("EDIT", "C", 3, UUID.randomUUID()))).status());
        assertEquals(4, commandService.change(hod, department, 101,
                new HandoverPatientPprService.Change("SET", "C", 3, UUID.randomUUID())).version());

        var history = service.history(hod, department, 101);
        assertEquals(4, history.size());
        assertEquals("SET", history.get(0).eventType());
        assertNull(history.get(0).oldComment());
        assertEquals("A", history.get(0).newComment());
        assertEquals("EDIT", history.get(1).eventType());
        assertEquals("A", history.get(1).oldComment());
        assertEquals("B", history.get(1).newComment());
        assertEquals("CLEAR", history.get(2).eventType());
        assertEquals("B", history.get(2).oldComment());
        assertNull(history.get(2).newComment());
        assertEquals("SET", history.get(3).eventType());
    }

    @Test
    void replayAndVersionConflictsAreExplicit() {
        var key = UUID.randomUUID();
        var first = commandService.change(hod, department, 101,
                new HandoverPatientPprService.Change("SET", "A", 0, key));
        var replay = commandService.change(hod, department, 101,
                new HandoverPatientPprService.Change("SET", "A", 0, key));
        assertEquals(first, replay);
        assertEquals(1, service.history(hod, department, 101).size());
        assertEquals(409, failure(() -> commandService.change(hod, department, 101,
                new HandoverPatientPprService.Change("SET", "B", 0, key))).status());
        assertEquals(409, failure(() -> commandService.change(hod, department, 101,
                new HandoverPatientPprService.Change("EDIT", "B", 0, UUID.randomUUID()))).status());
    }

    @Test
    void patientMustBelongToDepartmentAndSourceFailuresAreHonest() {
        when(mis.getPatient(555L)).thenReturn(Optional.of(PatientDTO.builder()
                .id(555L).departmentId(37L).build()));
        assertEquals(422, failure(() -> commandService.change(hod, department, 555,
                new HandoverPatientPprService.Change("SET", "A", 0, UUID.randomUUID()))).status());
        when(mis.getPatient(556L)).thenReturn(Optional.empty());
        assertEquals(404, failure(() -> commandService.change(hod, department, 556,
                new HandoverPatientPprService.Change("SET", "A", 0, UUID.randomUUID()))).status());
        when(mis.getPatient(557L)).thenThrow(new IllegalStateException("synthetic outage"));
        assertEquals(503, failure(() -> commandService.change(hod, department, 557,
                new HandoverPatientPprService.Change("SET", "A", 0, UUID.randomUUID()))).status());
        assertEquals(404, failure(() -> commandService.change(hod, UUID.randomUUID(), 101,
                new HandoverPatientPprService.Change("SET", "A", 0, UUID.randomUUID()))).status());
        assertEquals(400, failure(() -> commandService.change(hod, department, 101,
                new HandoverPatientPprService.Change("SET", "   ", 0, UUID.randomUUID()))).status());
    }

    @Test
    void asOfUsesImmutableEventsAndIgnoresLaterChanges() {
        Instant setAt = NOW.minusSeconds(300);
        Instant editAt = NOW.minusSeconds(120);
        Instant clearAt = NOW.minusSeconds(60);
        insertEventAt(101, 1, "SET", false, true, null, "Старий", setAt);
        insertEventAt(101, 2, "EDIT", true, true, "Старий", "Новий", editAt);

        assertEquals(0, service.asOf(doctor, department, List.of(101L), setAt.minusSeconds(1)).size());
        var atSet = service.asOf(doctor, department, List.of(101L), setAt).getFirst();
        assertTrue(atSet.active());
        assertEquals("Старий", atSet.comment());
        assertEquals(1, atSet.version());
        var atEdit = service.asOf(doctor, department, List.of(101L), editAt).getFirst();
        assertEquals("Новий", atEdit.comment());
        assertEquals(2, atEdit.version());

        insertEventAt(101, 3, "CLEAR", true, false, "Новий", null, clearAt);
        var atClear = service.asOf(doctor, department, List.of(101L), clearAt).getFirst();
        assertFalse(atClear.active());
        assertNull(atClear.comment());
        assertEquals(3, atClear.version());
        assertTrue(service.states(doctor, department, List.of(101L)).isEmpty());
        assertEquals(404, failure(() -> service.asOf(outsider, department, List.of(101L), NOW)).status());
    }

    private void insertState(long patientId, boolean active, String comment, long version) {
        jdbc.update("INSERT INTO patient_ppr_state (department_id, patient_id, active, comment, version, "
                        + "last_actor_id, last_actor_role, last_changed_at) VALUES (?, ?, ?, ?, ?, 1, 'DOCTOR', ?)",
                department, patientId, active, comment, version, Timestamp.from(NOW));
    }

    private void insertEvent(long patientId, long version, String type, boolean oldActive, boolean newActive,
            String oldComment, String newComment) {
        insertEventAt(patientId, version, type, oldActive, newActive, oldComment, newComment, NOW);
    }

    private void insertEventAt(long patientId, long version, String type, boolean oldActive, boolean newActive,
            String oldComment, String newComment, Instant occurredAt) {
        UUID requestKey = UUID.randomUUID();
        jdbc.update("INSERT INTO patient_ppr_events (id, department_id, patient_id, version, event_type, "
                        + "old_active, new_active, old_comment, new_comment, actor_id, actor_role, occurred_at, "
                        + "request_key, payload_hash) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, 'DOCTOR', ?, ?, ?)",
                UUID.randomUUID(), department, patientId, version, type, oldActive, newActive, oldComment,
                newComment, Timestamp.from(occurredAt), requestKey, "hash:" + requestKey);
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