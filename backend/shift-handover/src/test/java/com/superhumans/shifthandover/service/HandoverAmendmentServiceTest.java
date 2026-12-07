package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import liquibase.integration.spring.SpringLiquibase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class HandoverAmendmentServiceTest {
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private HandoverService core;
    private HandoverClinicalService clinical;
    private HandoverAmendmentService service;
    private HandoverUserContext users;
    private HandoverService.Result parent;
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-27T06:00:00Z"), ZoneOffset.UTC);
    private final List<com.superhumans.audit.AuditEvent> events = new ArrayList<>();
    private final HandoverService.Actor outgoing = new HandoverService.Actor(1, "DOCTOR");
    private final HandoverService.Actor incoming = new HandoverService.Actor(2, "DOCTOR");
    private final HandoverService.Actor head = new HandoverService.Actor(3, "HEAD_OF_DEPARTMENT");
    private final HandoverService.Actor replacement = new HandoverService.Actor(4, "DOCTOR");
    private final UUID department = UUID.randomUUID();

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
        users = mock(HandoverUserContext.class);
        core = new HandoverService(jdbc, tx, clock, new ManualHandoverSourceGuard(jdbc), HandoverAuditFixture.silent());
        clinical = new HandoverClinicalService(core, jdbc, clock, () -> null, HandoverAuditFixture.silent());
        service = service(jdbc);
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, manages_assignments) "
                + "VALUES (?, 1, TRUE), (?, 2, FALSE), (?, 3, TRUE), (?, 4, FALSE)",
                department, department, department, department);
        parent = core.create(outgoing, department, LocalDate.of(2026, 11, 27), 1, 2);
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void separateLifecycleDoesNotChangeCompletedParentSnapshotStatusVersionOrAcceptanceTime() {
        failure(422, () -> service.create(outgoing, parent.id(), create()));
        complete();
        var original = core.revision(incoming, parent.id(), 1);
        var acceptedAt = jdbc.queryForObject("SELECT accepted_at FROM handovers WHERE id = ?", java.sql.Timestamp.class, parent.id());
        var amendment = service.create(outgoing, parent.id(), create());
        assertEquals("DRAFT", amendment.status());
        amendment = service.edit(outgoing, parent.id(), amendment.id(),
                new HandoverAmendmentService.Edit(UUID.randomUUID(), 0, "Уточнений синтетичний зміст", "Уточнення"));
        amendment = service.submit(outgoing, parent.id(), amendment.id(), action(amendment));
        assertEquals("SUBMITTED", amendment.status());
        assertEquals("COMPLETED", core.get(incoming, parent.id()).handover().status());
        amendment = service.acknowledge(incoming, parent.id(), amendment.id(), action(amendment));
        var view = service.get(incoming, parent.id(), amendment.id());
        assertEquals("ACKNOWLEDGED", view.status());
        assertEquals(1, view.authorId());
        assertEquals(2L, view.acknowledgedBy());
        assertEquals("DOCTOR", view.acknowledgedRole());
        assertNotNull(view.submittedAt());
        assertNotNull(view.acknowledgedAt());
        assertEquals(parent, core.get(incoming, parent.id()).handover());
        assertEquals(original, core.revision(incoming, parent.id(), 1));
        assertEquals(acceptedAt, jdbc.queryForObject("SELECT accepted_at FROM handovers WHERE id = ?",
                java.sql.Timestamp.class, parent.id()));
        assertEquals(4, count("handover_amendment_history"));
    }

    @Test
    void amendmentCommandsEmitTheirCanonicalActions() {
        complete();
        var amendment = service.create(outgoing, parent.id(), create());
        amendment = service.edit(outgoing, parent.id(), amendment.id(),
                new HandoverAmendmentService.Edit(UUID.randomUUID(), 0, "Уточнений синтетичний зміст", "Уточнення"));
        var assignable = service.create(outgoing, parent.id(), create());
        service.assign(head, parent.id(), assignable.id(),
                new HandoverAmendmentService.Assign(UUID.randomUUID(), 0, 4, "Synthetic reassignment"));
        amendment = service.submit(outgoing, parent.id(), amendment.id(), action(amendment));
        service.acknowledge(incoming, parent.id(), amendment.id(), action(amendment));

        List<String> codes = events.stream().map(com.superhumans.audit.AuditEvent::action).toList();
        assertTrue(codes.containsAll(List.of(
                "handover.amendment.create",
                "handover.amendment.edit",
                "handover.amendment.submit",
                "handover.amendment.acknowledge",
                "handover.amendment.recipient_assign")), codes.toString());
    }

    @Test
    void replayIsStableAndDifferentPayloadOrStaleVersionIsRejected() {
        complete();
        var input = create();
        var created = service.create(outgoing, parent.id(), input);
        assertEquals(created, service.create(outgoing, parent.id(), input));
        assertEquals(1, count("handover_amendments"));
        failure(409, () -> service.create(outgoing, parent.id(), new HandoverAmendmentService.Create(
                input.requestKey(), parent.version(), 1, "Different text", input.reason())));
        var submit = action(created);
        var submitted = service.submit(outgoing, parent.id(), created.id(), submit);
        assertEquals(submitted, service.submit(outgoing, parent.id(), created.id(), submit));
        failure(409, () -> service.acknowledge(incoming, parent.id(), created.id(), action(created)));
        var acknowledge = action(submitted);
        var confirmed = service.acknowledge(incoming, parent.id(), created.id(), acknowledge);
        assertEquals(confirmed, service.acknowledge(incoming, parent.id(), created.id(), acknowledge));
        assertEquals(3, count("handover_amendment_commands"));
    }

    @Test
    void submittedTextAndAcknowledgedRecordCannotBeEditedOrReassigned() {
        complete();
        var submitted = submitCreated();
        failure(422, () -> service.edit(outgoing, parent.id(), submitted.id(),
                new HandoverAmendmentService.Edit(UUID.randomUUID(), submitted.version(), "Rewrite", "Reason")));
        var acknowledged = service.acknowledge(incoming, parent.id(), submitted.id(), action(submitted));
        failure(422, () -> service.assign(head, parent.id(), acknowledged.id(),
                new HandoverAmendmentService.Assign(UUID.randomUUID(), acknowledged.version(), 4, "Too late")));
    }

    @Test
    void scopedReassignmentDoesNotSignForAbsentRecipientOrChangePrimaryRecipient() {
        complete();
        var submitted = submitCreated();
        failure(403, () -> service.assign(incoming, parent.id(), submitted.id(),
                new HandoverAmendmentService.Assign(UUID.randomUUID(), submitted.version(), 4, "No authority")));
        var assigned = service.assign(head, parent.id(), submitted.id(),
                new HandoverAmendmentService.Assign(UUID.randomUUID(), submitted.version(), 4, "Недоступний первинний приймач"));
        verify(users).requireDoctor(4);
        failure(403, () -> service.acknowledge(incoming, parent.id(), assigned.id(), action(assigned)));
        var confirmed = service.acknowledge(replacement, parent.id(), assigned.id(), action(assigned));
        assertEquals(4L, service.get(head, parent.id(), confirmed.id()).acknowledgedBy());
        assertEquals(2L, core.get(incoming, parent.id()).incomingDoctorId());
        assertEquals(parent, core.get(incoming, parent.id()).handover());
        failure(403, () -> service.create(incoming, parent.id(), create()));
    }

    @Test
    void scopeIdentifiersReasonAndPageBoundsAreValidated() {
        complete();
        var created = service.create(outgoing, parent.id(), create());
        failure(404, () -> service.get(new HandoverService.Actor(99, "DOCTOR"), parent.id(), created.id()));
        failure(404, () -> service.get(incoming, parent.id(), UUID.randomUUID()));
        failure(404, () -> service.get(incoming, UUID.randomUUID(), created.id()));
        failure(400, () -> service.create(outgoing, parent.id(),
                new HandoverAmendmentService.Create(UUID.randomUUID(), parent.version(), 1, "Text", " ")));
        failure(400, () -> service.list(incoming, parent.id(), 0, 101));
        failure(409, () -> service.create(outgoing, parent.id(),
                new HandoverAmendmentService.Create(UUID.randomUUID(), parent.version(), 2, "Text", "Reason")));
        assertEquals(1, service.list(incoming, parent.id(), 0, 1).total());
        assertTrue(service.list(incoming, parent.id(), 1, 1).items().isEmpty());
        failure(403, () -> service.acknowledge(outgoing, parent.id(),
                service.submit(outgoing, parent.id(), created.id(), action(created)).id(),
                new HandoverAmendmentService.Action(UUID.randomUUID(), 1)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"INSERT INTO handover_events", "INSERT INTO handover_notifications",
        "INSERT INTO handover_amendment_history", "INSERT INTO handover_amendment_commands"})
    void mandatoryWriteFailureRollsBackAmendmentAuditNotificationAndReplay(String prefix) {
        complete();
        int events = count("handover_events");
        int queue = count("handover_notifications");
        JdbcTemplate broken = spy(jdbc);
        doThrow(new IllegalStateException("Synthetic mandatory write failure")).when(broken)
                .update(startsWith(prefix), any(Object[].class));
        assertThrows(IllegalStateException.class, () -> service(broken).create(outgoing, parent.id(), create()));
        assertEquals(0, count("handover_amendments"));
        assertEquals(0, count("handover_amendment_history"));
        assertEquals(0, count("handover_amendment_commands"));
        assertEquals(events, count("handover_events"));
        assertEquals(queue, count("handover_notifications"));
        assertEquals(parent, core.get(incoming, parent.id()).handover());
    }

    @Test
    void failedAcknowledgementDoesNotLeaveSignatureOrConsumeRequestKey() {
        complete();
        var submitted = submitCreated();
        var action = action(submitted);
        JdbcTemplate broken = spy(jdbc);
        doThrow(new IllegalStateException("Synthetic replay journal failure")).when(broken)
                .update(startsWith("INSERT INTO handover_amendment_commands"), any(Object[].class));
        assertThrows(IllegalStateException.class,
                () -> service(broken).acknowledge(incoming, parent.id(), submitted.id(), action));
        var beforeRetry = service.get(incoming, parent.id(), submitted.id());
        assertEquals("SUBMITTED", beforeRetry.status());
        assertNull(beforeRetry.acknowledgedBy());
        assertNull(beforeRetry.acknowledgedAt());
        assertEquals(2, count("handover_amendment_history"));
        assertEquals("ACKNOWLEDGED", service.acknowledge(incoming, parent.id(), submitted.id(), action).status());
        assertEquals(parent, core.get(incoming, parent.id()).handover());
    }

    private HandoverAmendmentService service(JdbcTemplate template) {
        var eventCore = new HandoverService(template, tx, clock, new ManualHandoverSourceGuard(template), HandoverAuditFixture.silent());
        return new HandoverAmendmentService(eventCore, template, tx, clock, users,
                HandoverAuditFixture.recording(events));
    }

    private HandoverAmendmentService.Create create() {
        return new HandoverAmendmentService.Create(UUID.randomUUID(), parent.version(), parent.revision(),
                "Синтетичне уточнення після завершення", "Пізно внесені синтетичні дані");
    }

    private HandoverAmendmentService.Action action(HandoverAmendmentService.Result value) {
        return new HandoverAmendmentService.Action(UUID.randomUUID(), value.version());
    }

    private HandoverAmendmentService.Result submitCreated() {
        var created = service.create(outgoing, parent.id(), create());
        return service.submit(outgoing, parent.id(), created.id(), action(created));
    }

    private void complete() {
        primary("EDIT", outgoing);
        parent = clinical.attest(outgoing, parent.id(), new HandoverClinicalService.Attest(
                new HandoverClinicalService.Mutation(UUID.randomUUID(), parent.version(), 1),
                "Manual reserve", "Synthetic whole department review", true));
        primary("READY", outgoing);
        primary("SUBMIT", outgoing);
        parent = clinical.acknowledge(incoming, parent.id(),
                new HandoverClinicalService.Mutation(UUID.randomUUID(), parent.version(), 1));
        primary("ACCEPT", incoming);
    }

    private void primary(String operation, HandoverService.Actor actor) {
        parent = core.execute(actor, parent.id(), new HandoverService.Command(UUID.randomUUID(),
                parent.version(), 1, operation, "Synthetic empty handover", true, true, false, ""));
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private void failure(int status, org.junit.jupiter.api.function.Executable action) {
        assertEquals(status, assertThrows(HandoverFailure.class, action).status());
    }
}

