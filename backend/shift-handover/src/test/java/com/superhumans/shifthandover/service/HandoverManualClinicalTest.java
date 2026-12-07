package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;

import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import com.superhumans.shifthandover.domain.AdministrativeConfirmationPolicy;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import liquibase.integration.spring.SpringLiquibase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Manual clinical capture is list-scoped; ICU episodes are not a handover source. */
class HandoverManualClinicalTest {
    private static final long MIS_DEPARTMENT = 19L;
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private HandoverService core;
    private HandoverClinicalService clinical;
    private ManualHandoverSourceGuard guard;
    private HandoverService.Result current;
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-27T06:00:00Z"), ZoneOffset.UTC);
    private final HandoverService.Actor outgoing = new HandoverService.Actor(1, "DOCTOR");
    private final HandoverService.Actor incoming = new HandoverService.Actor(2, "DOCTOR");
    private final UUID department = UUID.randomUUID();
    private final StubHandoverPrescriptionDirectory lists = new StubHandoverPrescriptionDirectory();
    private final java.util.List<com.superhumans.audit.AuditEvent> events = new java.util.ArrayList<>();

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
        guard = new ManualHandoverSourceGuard(jdbc, () -> lists);
        core = new HandoverService(jdbc, tx, clock, guard, () -> lists, HandoverAuditFixture.silent());
        clinical = new HandoverClinicalService(core, jdbc, clock, () -> lists,
                HandoverAuditFixture.recording(events));
        jdbc.update("INSERT INTO handover_departments (department_id, name, mis_department_id, updated_at, updated_by) "
                        + "VALUES (?, 'Синтетичне відділення', ?, ?, 1)", department, MIS_DEPARTMENT,
                java.sql.Timestamp.from(clock.instant()));
        jdbc.update("INSERT INTO handover_department_members "
                + "(department_id, user_id, manages_assignments) VALUES (?, 1, TRUE), (?, 2, FALSE)",
                department, department);
        current = core.create(outgoing, department, LocalDate.of(2026, 11, 27), 1, 2);
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void explicitManualEmptyHandoverCanActuallyBeConfirmedWithoutInventingStatistics() {
        edit(true);
        failure(503, () -> transition(outgoing, "READY", false));
        failure(400, () -> clinical.attest(outgoing, current.id(),
                new HandoverClinicalService.Attest(mutation(), "Source unavailable", "Manual review", false)));
        attest();
        var source = clinical.source(outgoing, current.id(), 1);
        assertEquals("MANUAL_FALLBACK", source.mode());
        assertEquals("UNAVAILABLE", source.statisticsStatus());
        assertEquals(1, source.actorId());
        transition(outgoing, "READY", false);
        transition(outgoing, "SUBMIT", false);
        failure(422, () -> transition(incoming, "ACCEPT", false));
        acknowledge(incoming);
        transition(incoming, "ACCEPT", false);
        assertEquals("COMPLETED", current.status());
        assertEquals(source.id(), clinical.source(incoming, current.id(), 1).id());
    }

    @Test
    void clinicalCommandsEmitTheirCanonicalActions() {
        edit(false);
        addCard(list(), complete());
        attest();
        transition(outgoing, "READY", false);
        transition(outgoing, "SUBMIT", false);
        var cards = clinical.cards(incoming, current.id(), 1);
        acknowledge(incoming);
        review(incoming, cards.getFirst().id(), true);
        review(incoming, cards.getFirst().id(), false);

        var actions = events.stream().map(com.superhumans.audit.AuditEvent::action).distinct().toList();
        assertTrue(actions.containsAll(java.util.List.of(
                "handover.clinical.card.save",
                "handover.clinical.source.attest",
                "handover.clinical.source.acknowledge",
                "handover.clinical.review.confirm",
                "handover.clinical.review.withdraw")), actions.toString());
    }

    @Test
    void everyCardRequiresActualAcceptingActorsExplicitReviewAndUnreviewBlocksAcceptance() {
        edit(false);
        addCard(list(), complete());
        addCard(list(), complete());
        attest();
        transition(outgoing, "READY", false);
        transition(outgoing, "SUBMIT", false);
        var cards = clinical.cards(incoming, current.id(), 1);
        assertTrue(cards.stream().noneMatch(HandoverClinicalService.Card::reviewed));
        acknowledge(incoming);
        review(incoming, cards.getFirst().id(), true);
        failure(422, () -> transition(incoming, "ACCEPT", false));
        review(incoming, cards.getLast().id(), true);
        review(incoming, cards.getFirst().id(), false);
        failure(422, () -> transition(incoming, "ACCEPT", false));
        review(incoming, cards.getFirst().id(), true);
        transition(incoming, "ACCEPT", false);
        assertEquals("COMPLETED", current.status());
    }

    @Test
    void contentEditInvalidatesAttestationAndIncompleteSectionsDoNotPassReadiness() {
        edit(false);
        UUID list = list();
        addCard(list, Map.of("state", "Synthetic state"));
        attest();
        failure(422, () -> transition(outgoing, "READY", false));
        addCard(list, complete());
        failure(503, () -> transition(outgoing, "READY", false));
        attest();
        transition(outgoing, "READY", false);
        edit(false);
        assertEquals("DRAFT", current.status());
        failure(503, () -> transition(outgoing, "READY", false));
    }

    @Test
    void listVersionChangeBlocksOldAcceptAndReturnRequiresNewSourceAndReviews() {
        edit(false);
        UUID list = list();
        addCard(list, complete());
        attest();
        var originalSource = clinical.source(outgoing, current.id(), 1);
        transition(outgoing, "READY", false);
        transition(outgoing, "SUBMIT", false);
        var originalCard = clinical.cards(incoming, current.id(), 1).getFirst();
        review(incoming, originalCard.id(), true);
        acknowledge(incoming);
        lists.add(list, 900001, MIS_DEPARTMENT, "Saved", 2);
        failure(409, () -> transition(incoming, "ACCEPT", false));
        transition(incoming, "RETURN", false);
        assertEquals(2, current.revision());
        assertEquals(originalSource.id(), clinical.source(outgoing, current.id(), 1).id());
        var cloned = clinical.cards(outgoing, current.id(), 2).getFirst();
        assertNotEquals(originalCard.id(), cloned.id());
        assertFalse(cloned.reviewed());
        addCard(list, complete()); // Explicitly refresh the local list version.
        attest();
        transition(outgoing, "READY", false);
        transition(outgoing, "SUBMIT", false);
        acknowledge(incoming);
        failure(422, () -> transition(incoming, "ACCEPT", false));
        review(incoming, cloned.id(), true);
        transition(incoming, "ACCEPT", false);
    }

    @Test
    void explicitAdministrativeBothSidesStillNeedAdministratorsOwnCardReviewAndSourceAcknowledgement() {
        edit(false);
        addCard(list(), complete());
        attest();
        transition(outgoing, "READY", false);
        var admin = new HandoverService.Actor(10, "ADMINISTRATOR");
        new AdministrativeGrantService(jdbc, tx, clock).grant(10,
                AdministrativeConfirmationPolicy.Role.ADMINISTRATOR, 10, department,
                clock.instant(), clock.instant().plusSeconds(3600), "Explicit synthetic authority");
        transition(admin, "SUBMIT", true);
        UUID card = clinical.cards(incoming, current.id(), 1).getFirst().id();
        review(incoming, card, true);
        acknowledge(incoming);
        failure(422, () -> transition(admin, "ACCEPT", true));
        review(admin, card, true);
        acknowledge(admin);
        transition(admin, "ACCEPT", true);
        assertEquals("COMPLETED", current.status());
    }

    @Test
    void scopedIdentityReadRejectsForeignListAndFrozenCardsCannotBeEdited() {
        edit(false);
        failure(404, () -> addCard(UUID.randomUUID(), complete()));
        assertTrue(clinical.cards(outgoing, current.id(), 1).isEmpty());
        UUID valid = list();
        addCard(valid, complete());
        attest();
        transition(outgoing, "READY", false);
        transition(outgoing, "SUBMIT", false);
        failure(422, () -> addCard(valid, complete()));
        failure(404, () -> clinical.cards(new HandoverService.Actor(99, "DOCTOR"), current.id(), 1));
        failure(404, () -> clinical.review(incoming, current.id(), UUID.randomUUID(), mutation(), true));
    }

    @Test
    void attestationReplayIsStableAndAuditFailureRollsBackSourcePointerAndEvidence() {
        edit(true);
        var input = new HandoverClinicalService.Attest(mutation(), "Manual fallback", "Synthetic manual department review", true);
        current = clinical.attest(outgoing, current.id(), input);
        var source = clinical.source(outgoing, current.id(), 1);
        assertEquals(current, clinical.attest(outgoing, current.id(), input));
        assertEquals(source.id(), clinical.source(outgoing, current.id(), 1).id());
        edit(true);
        JdbcTemplate broken = spy(jdbc);
        doThrow(new IllegalStateException("Synthetic mandatory audit failure")).when(broken)
                .update(startsWith("INSERT INTO handover_events"), any(Object[].class));
        var brokenCore = new HandoverService(broken, tx, clock, guard, () -> lists, HandoverAuditFixture.silent());
        var brokenClinical = new HandoverClinicalService(brokenCore, broken, clock, () -> lists, HandoverAuditFixture.silent());
        assertThrows(IllegalStateException.class, () -> brokenClinical.attest(outgoing, current.id(),
                new HandoverClinicalService.Attest(mutation(), "Reason", "Provenance", true)));
        assertNull(jdbc.queryForObject("SELECT source_attestation_id FROM handovers WHERE id = ?", UUID.class, current.id()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_attestations", Integer.class));
    }

    @Test
    void cardEditingCannotForgeOrReplaceServerOwnedInclusionReason() {
        edit(false);
        UUID list = list();
        var forged = new HandoverClinicalService.CardInput(mutation(), list, "PPR", complete());
        failure(422, () -> clinical.putCard(outgoing, current.id(), forged));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ?",
                Integer.class, current.id()));

        addCard(list, complete());
        var relabel = new HandoverClinicalService.CardInput(mutation(), list, "TASK", complete());
        failure(422, () -> clinical.putCard(outgoing, current.id(), relabel));
        assertEquals("Ручне включення для синтетичної перевірки",
                jdbc.queryForObject("SELECT inclusion_reason FROM handover_patient_snapshots WHERE handover_id = ?",
                        String.class, current.id()));

        jdbc.update("UPDATE handover_patient_snapshots SET inclusion_reason = 'PPR' WHERE handover_id = ?", current.id());
        failure(422, () -> clinical.putCard(outgoing, current.id(), new HandoverClinicalService.CardInput(
                mutation(), list, "Ручне включення для синтетичної перевірки", complete())));
        current = clinical.putCard(outgoing, current.id(), new HandoverClinicalService.CardInput(
                mutation(), list, "PPR", complete()));
        assertEquals("PPR", jdbc.queryForObject("SELECT inclusion_reason FROM handover_patient_snapshots WHERE handover_id = ?",
                String.class, current.id()));
    }

    @Test
    void cardCannotUseIdentityReturnedForAnotherList() {
        edit(false);
        UUID actual = list();
        UUID requested = UUID.randomUUID();
        HandoverPrescriptionDirectory substituted = new HandoverPrescriptionDirectory() {
            @Override
            public List<ListRef> listActiveByDepartment(long misDepartmentId) {
                return List.of();
            }

            @Override
            public Optional<ListSnapshot> load(UUID listId) {
                return lists.load(actual);
            }
        };
        var unsafeInput = new HandoverClinicalService.CardInput(mutation(), requested,
                "Ручна картка", complete());
        var scopedClinical = new HandoverClinicalService(core, jdbc, clock, () -> substituted, HandoverAuditFixture.silent());
        failure(404, () -> scopedClinical.putCard(outgoing, current.id(), unsafeInput));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ?",
                Integer.class, current.id()));
    }

    private UUID list() {
        UUID id = UUID.randomUUID();
        lists.add(id, 900001, MIS_DEPARTMENT, "Saved", 1);
        return id;
    }

    private Map<String, String> complete() {
        return HandoverClinicalContent.FIELDS.stream().collect(Collectors.toMap(key -> key, key -> "Не застосовується (синтетичний тест)."));
    }

    private HandoverClinicalService.Mutation mutation() {
        return new HandoverClinicalService.Mutation(UUID.randomUUID(), current.version(), current.revision());
    }

    private void addCard(UUID list, Map<String, String> content) {
        current = clinical.putCard(outgoing, current.id(), new HandoverClinicalService.CardInput(
                mutation(), list, "Ручне включення для синтетичної перевірки", content));
    }

    private void attest() {
        current = clinical.attest(outgoing, current.id(), new HandoverClinicalService.Attest(
                mutation(), "Автоматичні джерела недоступні (тест).", "Ручна перевірка всього відділення (тест).", true));
    }

    private void acknowledge(HandoverService.Actor actor) {
        current = clinical.acknowledge(actor, current.id(), mutation());
    }

    private void review(HandoverService.Actor actor, UUID card, boolean value) {
        current = clinical.review(actor, current.id(), card, mutation(), value);
    }

    private void edit(boolean noIssues) {
        current = core.execute(outgoing, current.id(), new HandoverService.Command(UUID.randomUUID(),
                current.version(), current.revision(), "EDIT", "Синтетична передача", noIssues, false, false, ""));
    }

    private void transition(HandoverService.Actor actor, String operation, boolean administrative) {
        current = core.execute(actor, current.id(), new HandoverService.Command(UUID.randomUUID(),
                current.version(), current.revision(), operation, null, false, true, administrative, "Synthetic reason"));
    }

    private void failure(int code, org.junit.jupiter.api.function.Executable action) {
        assertEquals(code, assertThrows(HandoverFailure.class, action).status());
    }
}