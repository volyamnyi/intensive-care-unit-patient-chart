package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.*;

import com.superhumans.handovercontract.HandoverEpisodeReader;
import com.superhumans.shifthandover.domain.AdministrativeConfirmationPolicy;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import liquibase.integration.spring.SpringLiquibase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class HandoverRecipientServiceTest {
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private HandoverService core;
    private HandoverClinicalService clinical;
    private HandoverRecipientService service;
    private HandoverUserContext users;
    private HandoverService.Result current;
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-27T06:00:00Z"), ZoneOffset.UTC);
    private final UUID department = UUID.randomUUID();
    private final UUID listId = UUID.randomUUID();
    private final StubHandoverPrescriptionDirectory lists = new StubHandoverPrescriptionDirectory()
            .add(listId, 900001, 19, "Saved", 1);
    private final HandoverService.Actor outgoing = new HandoverService.Actor(1, "DOCTOR");
    private final HandoverService.Actor incoming = new HandoverService.Actor(2, "DOCTOR");
    private final HandoverService.Actor head = new HandoverService.Actor(3, "HEAD_OF_DEPARTMENT");
    private final HandoverService.Actor replacement = new HandoverService.Actor(4, "DOCTOR");
    private final List<com.superhumans.audit.AuditEvent> events = new ArrayList<>();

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
        core = core(jdbc);
        org.mockito.Mockito.doThrow(new HandoverFailure(422, "BUSINESS_RULE", "Невідомий лікар"))
                .when(users).requireDoctor(99);
        clinical = new HandoverClinicalService(core, jdbc, clock, () -> lists, HandoverAuditFixture.silent());
        service = service(jdbc);
        jdbc.update("INSERT INTO handover_departments (department_id, name, mis_department_id, updated_at, updated_by) "
                + "VALUES (?, 'Синтетичне відділення', 19, ?, 1)", department, java.sql.Timestamp.from(clock.instant()));
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, manages_assignments) "
                + "VALUES (?, 1, TRUE), (?, 2, FALSE), (?, 3, TRUE), (?, 4, FALSE)", department, department, department, department);
        current = core.create(outgoing, department, LocalDate.of(2026, 11, 27), 1, 2);
        transition(outgoing, "EDIT");
        current = clinical.putCard(outgoing, current.id(), new HandoverClinicalService.CardInput(
                mutation(), listId, "Synthetic manual inclusion", HandoverClinicalContent.FIELDS.stream()
                .collect(Collectors.toMap(key -> key, key -> "Синтетичні дані / не застосовується."))));
        attestAndSubmit();
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void recipientCommandsEmitTheirCanonicalActions() {
        current = service.noShow(outgoing, current.id(), report());
        current = service.assign(head, current.id(), assign(4));
        var escalation = service.escalations(head, current.id()).getFirst();
        service.acknowledge(head, current.id(), escalation.id());

        var codes = events.stream().map(com.superhumans.audit.AuditEvent::action).toList();
        assertTrue(codes.containsAll(List.of(
                "handover.no_show.record",
                "handover.recipient.reassign",
                "handover.no_show.escalation.acknowledge")), codes.toString());
    }

    @Test
    void noShowBlocksAcceptanceAndNewRecipientMustReviewFrozenCardsAndSourcePersonally() {
        var original = core.revision(incoming, current.id(), 1);
        var source = clinical.source(incoming, current.id(), 1);
        var card = clinical.cards(incoming, current.id(), 1).getFirst();
        reviewAndAcknowledge(incoming);
        current = service.noShow(outgoing, current.id(), report());
        assertTrue(core.get(incoming, current.id()).noShow());
        failure(422, () -> transition(incoming, "ACCEPT"));
        current = service.assign(head, current.id(), assign(4));
        var view = core.get(replacement, current.id());
        assertEquals(4, view.incomingDoctorId());
        assertEquals(2, view.originalIncomingDoctorId());
        assertEquals(1, view.assignmentEpoch());
        assertFalse(view.noShow());
        assertEquals(original, core.revision(incoming, current.id(), 1));
        assertEquals(source.id(), clinical.source(replacement, current.id(), 1).id());
        assertEquals(card.id(), clinical.cards(replacement, current.id(), 1).getFirst().id());
        assertFalse(clinical.cards(replacement, current.id(), 1).getFirst().reviewed());
        failure(403, () -> clinical.review(incoming, current.id(), card.id(), mutation(), true));
        failure(422, () -> transition(replacement, "ACCEPT"));
        current = clinical.review(replacement, current.id(), card.id(), mutation(), true);
        failure(422, () -> transition(replacement, "ACCEPT"));
        current = clinical.acknowledge(replacement, current.id(), mutation());
        transition(replacement, "ACCEPT");
        assertEquals("COMPLETED", current.status());
        assertEquals(4, core.revision(replacement, current.id(), 1).confirmations().stream()
                .filter(value -> value.side().equals("INCOMING")).findFirst().orElseThrow().replacedDoctorId());
        var exception = service.exceptions(head, current.id(), 0, 20).items().getFirst();
        var assignment = service.assignments(head, current.id(), 0, 20).items().getFirst();
        assertEquals(2, exception.expectedDoctorId());
        assertEquals(1, exception.actorId());
        assertEquals(clock.instant(), exception.occurredAt());
        assertEquals(assignment.id(), exception.resolvedByAssignment());
        failure(422, () -> service.assign(head, current.id(), assign(2)));
    }

    @Test
    void noShowCreatesVisibleHeadEscalationAndHeadAcknowledgesIt() {
        current = service.noShow(outgoing, current.id(), report());
        var items = service.escalations(head, current.id());
        assertFalse(items.isEmpty());
        var acknowledged = service.acknowledge(head, current.id(), items.getFirst().id());
        assertEquals("ACKNOWLEDGED", acknowledged.status());
        assertEquals(3L, acknowledged.acknowledgedBy().longValue());
        assertEquals(items.getFirst().id(), service.escalations(head, current.id()).getFirst().id());
    }

    @Test
    void returningToPreviousRecipientDoesNotReviveOldReviewsOrAcknowledgement() {
        reviewAndAcknowledge(incoming);
        current = service.assign(head, current.id(), assign(4));
        reviewAndAcknowledge(replacement);
        current = service.assign(head, current.id(), assign(2));
        assertEquals(2, core.get(incoming, current.id()).assignmentEpoch());
        assertFalse(clinical.cards(incoming, current.id(), 1).getFirst().reviewed());
        failure(422, () -> transition(incoming, "ACCEPT"));
        UUID card = clinical.cards(incoming, current.id(), 1).getFirst().id();
        current = clinical.review(incoming, current.id(), card, mutation(), true);
        var withoutNewAck = current;
        assertEquals("HANDOVER_MANUAL_ACK_REQUIRED", assertThrows(HandoverFailure.class,
                () -> core.execute(incoming, withoutNewAck.id(), command("ACCEPT"))).code());
        current = clinical.acknowledge(incoming, current.id(), mutation());
        transition(incoming, "ACCEPT");
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM handover_recipient_source_acks "
                + "WHERE handover_id = ? AND actor_id = 2", Integer.class, current.id()));
    }

    @Test
    void noShowAndAssignmentReplayDoNotDuplicateEpochOrEvidence() {
        var report = report();
        current = service.noShow(outgoing, current.id(), report);
        assertEquals(current, service.noShow(outgoing, current.id(), report));
        failure(409, () -> service.noShow(outgoing, current.id(),
                new HandoverRecipientService.NoShow(report.mutation(), "Different reason")));
        var assign = assign(4);
        current = service.assign(head, current.id(), assign);
        assertEquals(current, service.assign(head, current.id(), assign));
        assertEquals(1, core.get(head, current.id()).assignmentEpoch());
        assertEquals(1, service.exceptions(head, current.id(), 0, 20).total());
        assertEquals(1, service.assignments(head, current.id(), 0, 20).total());
        verify(users, times(1)).requireDoctor(4);
    }

    @Test
    void roleAloneWrongScopeAndInvalidRecipientsCannotChangeResponsibility() {
        failure(403, () -> service.noShow(incoming, current.id(), report()));
        failure(403, () -> service.assign(incoming, current.id(), assign(4)));
        failure(404, () -> service.assign(new HandoverService.Actor(99, "DOCTOR"), current.id(), assign(4)));
        failure(422, () -> service.assign(outgoing, current.id(), assign(1)));
        failure(422, () -> service.assign(outgoing, current.id(), assign(2)));
        failure(422, () -> service.assign(outgoing, current.id(), assign(99)));
        failure(400, () -> service.noShow(outgoing, current.id(), new HandoverRecipientService.NoShow(mutation(), " ")));
        failure(400, () -> service.exceptions(head, current.id(), 0, 101));
        assertEquals(0, core.get(incoming, current.id()).assignmentEpoch());
        jdbc.update("UPDATE handover_department_members SET manages_assignments = FALSE "
                + "WHERE department_id = ? AND user_id = 3", department);
        current = service.assign(head, current.id(), assign(4));
        assertEquals(1, core.get(head, current.id()).assignmentEpoch());
    }

    @Test
    void reassignmentAfterNewRevisionResolvesOriginalNoShowWithoutDeletingHistory() {
        current = service.noShow(outgoing, current.id(), report());
        transition(incoming, "RETURN");
        attestAndSubmit();
        current = service.assign(head, current.id(), assign(4));
        var exception = service.exceptions(head, current.id(), 0, 20).items().getFirst();
        var assignment = service.assignments(head, current.id(), 0, 20).items().getFirst();
        assertEquals(1, exception.revision());
        assertEquals(2, assignment.revision());
        assertEquals(assignment.id(), exception.resolvedByAssignment());
        reviewAndAcknowledge(replacement);
        transition(replacement, "ACCEPT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"INSERT INTO handover_events", "INSERT INTO handover_notifications",
        "INSERT INTO handover_no_show_events", "INSERT INTO handover_commands"})
    void failedMandatoryWriteRollsBackNoShowFlagVersionHistoryAndReplay(String prefix) {
        var before = core.get(incoming, current.id());
        JdbcTemplate broken = spy(jdbc);
        doThrow(new IllegalStateException("Synthetic mandatory failure")).when(broken)
                .update(startsWith(prefix), any(Object[].class));
        assertThrows(IllegalStateException.class, () -> service(broken).noShow(outgoing, current.id(), report()));
        assertEquals(before, core.get(incoming, current.id()));
        assertEquals(0, service.exceptions(head, current.id(), 0, 20).total());
    }

    @Test
    void failedAssignmentEvidenceRollsBackRecipientEpochAndNoShowResolution() {
        current = service.noShow(outgoing, current.id(), report());
        var before = core.get(incoming, current.id());
        var input = assign(4);
        JdbcTemplate broken = spy(jdbc);
        doThrow(new IllegalStateException("Synthetic assignment evidence failure")).when(broken)
                .update(startsWith("INSERT INTO handover_recipient_assignments"), any(Object[].class));
        assertThrows(IllegalStateException.class, () -> service(broken).assign(head, current.id(), input));
        assertEquals(before, core.get(incoming, current.id()));
        assertNull(service.exceptions(head, current.id(), 0, 20).items().getFirst().resolvedByAssignment());
        current = service.assign(head, current.id(), input);
        assertEquals(1, core.get(replacement, current.id()).assignmentEpoch());
    }

    @Test
    void administrativeConfirmationDoesNotSilentlyResolveRecordedNoShow() {
        var admin = new HandoverService.Actor(10, "ADMINISTRATOR");
        new AdministrativeGrantService(jdbc, tx, clock).grant(10, AdministrativeConfirmationPolicy.Role.ADMINISTRATOR,
                10, department, clock.instant(), clock.instant().plusSeconds(3600), "Explicit synthetic authority");
        reviewAndAcknowledge(admin);
        current = service.noShow(outgoing, current.id(), report());
        var accept = new HandoverService.Command(UUID.randomUUID(), current.version(), current.revision(),
                "ACCEPT", null, false, true, true, "Administrative exception");
        assertEquals("HANDOVER_RECIPIENT_UNRESOLVED", assertThrows(HandoverFailure.class,
                () -> core.execute(admin, current.id(), accept)).code());
        assertTrue(core.get(head, current.id()).noShow());
    }

    private HandoverService core(JdbcTemplate template) {
        return new HandoverService(template, tx, clock, new ManualHandoverSourceGuard(template, () -> lists), () -> lists, HandoverAuditFixture.silent());
    }

    private HandoverRecipientService service(JdbcTemplate template) {
        return new HandoverRecipientService(core(template), template, tx, users,
                HandoverAuditFixture.recording(events));
    }

    private HandoverClinicalService.Mutation mutation() {
        return new HandoverClinicalService.Mutation(UUID.randomUUID(), current.version(), current.revision());
    }

    private HandoverRecipientService.NoShow report() {
        return new HandoverRecipientService.NoShow(mutation(), "Синтетична відмітка неприбуття");
    }

    private HandoverRecipientService.Assign assign(long doctor) {
        return new HandoverRecipientService.Assign(mutation(), doctor, "Явне тимчасове перепризначення (тест)");
    }

    private void attestAndSubmit() {
        current = clinical.attest(outgoing, current.id(), new HandoverClinicalService.Attest(
                mutation(), "Manual reserve", "Synthetic whole department review", true));
        transition(outgoing, "READY");
        transition(outgoing, "SUBMIT");
    }

    private void reviewAndAcknowledge(HandoverService.Actor actor) {
        for (var card : clinical.cards(actor, current.id(), current.revision())) {
            current = clinical.review(actor, current.id(), card.id(), mutation(), true);
        }
        current = clinical.acknowledge(actor, current.id(), mutation());
    }

    private HandoverService.Command command(String operation) {
        return new HandoverService.Command(UUID.randomUUID(), current.version(), current.revision(), operation,
                "Synthetic nonempty handover", false, true, false, "Synthetic reason");
    }

    private void transition(HandoverService.Actor actor, String operation) {
        current = core.execute(actor, current.id(), command(operation));
    }

    private void failure(int code, org.junit.jupiter.api.function.Executable action) {
        assertEquals(code, assertThrows(HandoverFailure.class, action).status());
    }
}
