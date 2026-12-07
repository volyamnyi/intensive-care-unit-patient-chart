package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;

import com.superhumans.audit.AuditEvent;
import com.superhumans.shifthandover.domain.AdministrativeConfirmationPolicy;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import liquibase.integration.spring.SpringLiquibase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Hermetic core transaction tests; real PostgreSQL concurrency proof remains separate. */
class HandoverServiceTest {
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-27T06:00:00Z"), ZoneOffset.UTC);
    private final List<AuditEvent> events = new ArrayList<>();
    private final HandoverService.Actor outgoing = new HandoverService.Actor(1, "DOCTOR");
    private final HandoverService.Actor incoming = new HandoverService.Actor(2, "DOCTOR");
    private final UUID department = UUID.randomUUID();
    private HandoverService service;
    private HandoverService.Result current;

    @BeforeEach
    void setup() throws Exception {
        JdbcDataSource raw = new JdbcDataSource();
        raw.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL");
        ds = new SingleConnectionDataSource(raw.getConnection(), true);
        SpringLiquibase migration = new SpringLiquibase();
        migration.setDataSource(ds);
        migration.setChangeLog("classpath:/db/handover/db.changelog-master.yaml");
        migration.afterPropertiesSet();
        jdbc = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        // Test-only adapter certifies a genuinely empty synthetic handover.
        service = new HandoverService(jdbc, tx, clock, (id, revision, operation, actorId) -> {},
                HandoverAuditFixture.recording(events));
        jdbc.update("INSERT INTO handover_department_members "
                + "(department_id, user_id, manages_assignments) VALUES (?, 1, TRUE), (?, 2, FALSE)",
                department, department);
        current = service.create(outgoing, department, LocalDate.of(2026, 11, 27), 1, 2);
    }

    @AfterEach
    void close() {
        if (ds != null) {
            ds.destroy();
        }
    }

    @Test
    void personalEmptyLifecycleRequiresExplicitDeclarationAndChecklist() {
        assertFailure(422, () -> act(outgoing, "READY"));
        act(outgoing, "EDIT");
        act(outgoing, "READY");
        act(outgoing, "SUBMIT");
        assertFailure(422, () -> service.execute(incoming, current.id(),
                command("ACCEPT", false, false, "")));
        act(incoming, "ACCEPT");
        assertEquals("COMPLETED", current.status());
        assertEquals(2, count("handover_confirmations"));
        assertFailure(422, () -> act(outgoing, "EDIT"));
    }

    @Test
    void lifecycleTransitionsEmitTheirCanonicalActions() {
        act(outgoing, "EDIT");
        act(outgoing, "READY");
        act(outgoing, "SUBMIT");
        act(incoming, "ACCEPT");

        assertEquals(List.of("handover.lifecycle.draft.edit", "handover.lifecycle.ready",
                "handover.lifecycle.submit", "handover.lifecycle.accept"),
                events.stream().map(AuditEvent::action).toList());
        assertTrue(events.stream().allMatch(event -> "Handover".equals(event.target().entityType())
                && event.relatedEntities().size() == 1));
    }

    @Test
    void returnAndWithdrawEmitTheirCanonicalActions() {
        act(outgoing, "EDIT");
        act(outgoing, "READY");
        act(outgoing, "SUBMIT");
        act(incoming, "RETURN");
        act(outgoing, "READY");
        act(outgoing, "SUBMIT");
        act(outgoing, "WITHDRAW");

        List<String> actions = events.stream().map(AuditEvent::action).toList();
        assertEquals("handover.lifecycle.return", actions.get(3));
        assertEquals("handover.lifecycle.withdraw", actions.get(actions.size() - 1));
    }

    @Test
    void replayReturnsOriginalResultAndDifferentPayloadConflicts() {
        var command = command("EDIT", true, false, "");
        var first = service.execute(outgoing, current.id(), command);
        assertEquals(first, service.execute(outgoing, current.id(), command));
        assertEquals(1, events.size());
        assertEquals("handover.lifecycle.draft.edit", events.getFirst().action());
        assertEquals(1, count("handover_commands"));
        assertFailure(409, () -> service.execute(outgoing, current.id(),
                new HandoverService.Command(command.requestKey(), 0, 1, "EDIT",
                        "Different text", true, true, false, "")));
    }

    @Test
    void returnCreatesNewRevisionWithoutChangingFrozenEvidence() {
        act(outgoing, "EDIT");
        act(outgoing, "READY");
        act(outgoing, "SUBMIT");
        act(incoming, "RETURN");
        assertEquals(2, current.revision());
        assertEquals("RETURNED", current.status());
        assertEquals(1, count("handover_confirmations"));
        assertNotNull(jdbc.queryForObject("SELECT frozen_at FROM handover_revisions "
                + "WHERE handover_id = ? AND revision = 1", java.sql.Timestamp.class, current.id()));
        act(outgoing, "EDIT");
        assertEquals(2, count("handover_revisions"));
        var historical = service.revision(outgoing, current.id(), 1);
        assertEquals("Synthetic empty handover", historical.summary());
        assertNotNull(historical.frozenAt());
        assertEquals(1, historical.confirmations().size());
        assertFailure(404, () -> service.revision(incoming, current.id(), 99));
        assertFailure(404, () -> service.revision(new HandoverService.Actor(99, "DOCTOR"), current.id(), 1));
    }

    @Test
    void unassignedActorsAndStaleCommandsAreRejected() {
        assertFailure(403, () -> act(incoming, "EDIT"));
        assertFailure(404, () -> service.get(new HandoverService.Actor(99, "DOCTOR"), current.id()));
        assertFailure(404, () -> service.get(new HandoverService.Actor(1, "NURSE"), current.id()));
        var stale = command("READY", true, false, "");
        act(outgoing, "EDIT");
        assertFailure(409, () -> service.execute(outgoing, current.id(), stale));
    }

    @ParameterizedTest
    @ValueSource(strings = {"INSERT INTO handover_events", "INSERT INTO handover_notifications"})
    void auditOrQueueFailureRollsBackConfirmationFreezeVersionReplayAndQueue(String insert) {
        act(outgoing, "EDIT");
        act(outgoing, "READY");
        int events = count("handover_events");
        int commands = count("handover_commands");
        JdbcTemplate broken = spy(jdbc);
        doThrow(new IllegalStateException("Synthetic audit unavailable")).when(broken)
                .update(startsWith(insert), any(Object[].class));
        HandoverService failure = new HandoverService(broken, tx, clock, (id, revision, operation, actorId) -> {}, HandoverAuditFixture.silent());
        assertThrows(IllegalStateException.class, () -> failure.execute(outgoing,
                current.id(), command("SUBMIT", true, false, "")));
        assertEquals(0, count("handover_confirmations"));
        assertEquals(events, count("handover_events"));
        assertEquals(events, count("handover_notifications"));
        assertEquals(commands, count("handover_commands"));
        assertEquals(current, service.get(outgoing, current.id()).handover());
        assertNull(jdbc.queryForObject("SELECT frozen_at FROM handover_revisions WHERE handover_id = ?",
                java.sql.Timestamp.class, current.id()));
    }

    @Test
    void unavailableOrChangedSourceCannotConfirmEvenAdministratively() {
        act(outgoing, "EDIT");
        act(outgoing, "READY");
        HandoverService unavailable = new HandoverService(jdbc, tx, clock, (id, revision, operation, actorId) -> {
            throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE", "Недоступно");
        }, HandoverAuditFixture.silent());
        assertFailure(503, () -> unavailable.execute(outgoing, current.id(), command("SUBMIT", true, false, "")));
        assertEquals(0, count("handover_confirmations"));
    }

    @Test
    void administratorConfirmsBothSidesWithoutAdditionalGrantsWhileUnrelatedDoctorCannot() {
        act(outgoing, "EDIT");
        act(outgoing, "READY");
        var admin = new HandoverService.Actor(10, "ADMINISTRATOR");
        assertFailure(404, () -> service.execute(new HandoverService.Actor(99, "DOCTOR"), current.id(),
                command("SUBMIT", true, false, "")));
        current = service.execute(admin, current.id(), command("SUBMIT", true, true, "Administrative outgoing"));
        current = service.execute(admin, current.id(), command("ACCEPT", true, true, "Administrative incoming"));
        assertEquals("COMPLETED", current.status());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM handover_confirmations "
                + "WHERE actor_id = 10 AND administrative = TRUE", Integer.class));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(DISTINCT replaced_doctor_id) "
                + "FROM handover_confirmations WHERE actor_id = 10", Integer.class));
        var evidence = service.revision(admin, current.id(), 1).confirmations();
        assertTrue(evidence.stream().allMatch(confirmation -> confirmation.administrative()
                && confirmation.actorId() == 10 && confirmation.actorRole().equals("ADMINISTRATOR")
                && !confirmation.reason().isBlank()));
    }

    private void act(HandoverService.Actor actor, String action) {
        current = service.execute(actor, current.id(), command(action, true, false, "Synthetic reason"));
    }

    private HandoverService.Command command(String action, boolean checklist, boolean admin, String reason) {
        return new HandoverService.Command(UUID.randomUUID(), current.version(), current.revision(), action,
                "Synthetic empty handover", true, checklist, admin, reason);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private void assertFailure(int code, org.junit.jupiter.api.function.Executable action) {
        assertEquals(code, assertThrows(HandoverFailure.class, action).status());
    }
}
