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
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import liquibase.integration.spring.SpringLiquibase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Real persisted manual guard, not a no-op source adapter. All data is synthetic. */
class HandoverManualClinicalTest {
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
    private final Map<UUID, HandoverEpisodeReader.Episode> episodes = new HashMap<>();
    private final HandoverEpisodeReader reader = id -> Optional.ofNullable(episodes.get(id));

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
        guard = new ManualHandoverSourceGuard(jdbc, () -> reader);
        core = new HandoverService(jdbc, tx, clock, guard);
        clinical = new HandoverClinicalService(core, jdbc, clock, () -> reader);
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
    void everyCardRequiresActualAcceptingActorsExplicitReviewAndUnreviewBlocksAcceptance() {
        edit(false);
        addCard(episode(), complete());
        addCard(episode(), complete());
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
        UUID episode = episode();
        addCard(episode, Map.of("state", "Synthetic state"));
        attest();
        failure(422, () -> transition(outgoing, "READY", false));
        addCard(episode, complete());
        failure(503, () -> transition(outgoing, "READY", false));
        attest();
        transition(outgoing, "READY", false);
        edit(false);
        assertEquals("DRAFT", current.status());
        failure(503, () -> transition(outgoing, "READY", false));
    }

    @Test
    void episodeVersionChangeBlocksOldAcceptAndReturnRequiresNewSourceAndReviews() {
        edit(false);
        UUID episode = episode();
        addCard(episode, complete());
        attest();
        var originalSource = clinical.source(outgoing, current.id(), 1);
        transition(outgoing, "READY", false);
        transition(outgoing, "SUBMIT", false);
        var originalCard = clinical.cards(incoming, current.id(), 1).getFirst();
        review(incoming, originalCard.id(), true);
        acknowledge(incoming);
        var old = episodes.get(episode);
        episodes.put(episode, new HandoverEpisodeReader.Episode(old.id(), old.patientId(), old.departmentId(),
                old.hospitalizationId(), 2, old.status(), old.ward(), old.bed()));
        failure(409, () -> transition(incoming, "ACCEPT", false));
        transition(incoming, "RETURN", false);
        assertEquals(2, current.revision());
        assertEquals(originalSource.id(), clinical.source(outgoing, current.id(), 1).id());
        var cloned = clinical.cards(outgoing, current.id(), 2).getFirst();
        assertNotEquals(originalCard.id(), cloned.id());
        assertFalse(cloned.reviewed());
        addCard(episode, complete()); // Explicitly refresh the local episode version.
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
        addCard(episode(), complete());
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
    void scopedIdentityReadRejectsForeignEpisodeAndFrozenCardsCannotBeEdited() {
        edit(false);
        UUID id = UUID.randomUUID();
        episodes.put(id, new HandoverEpisodeReader.Episode(id, 900001, UUID.randomUUID(), null, 1, "ACTIVE", "", ""));
        failure(404, () -> addCard(id, complete()));
        assertTrue(clinical.cards(outgoing, current.id(), 1).isEmpty());
        UUID valid = episode();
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
        var brokenCore = new HandoverService(broken, tx, clock, guard);
        var brokenClinical = new HandoverClinicalService(brokenCore, broken, clock, () -> reader);
        assertThrows(IllegalStateException.class, () -> brokenClinical.attest(outgoing, current.id(),
                new HandoverClinicalService.Attest(mutation(), "Reason", "Provenance", true)));
        assertNull(jdbc.queryForObject("SELECT source_attestation_id FROM handovers WHERE id = ?", UUID.class, current.id()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_attestations", Integer.class));
    }

    @Test
    void cardEditingCannotForgeOrReplaceServerOwnedInclusionReason() {
        edit(false);
        UUID episode = episode();
        var forged = new HandoverClinicalService.CardInput(mutation(), episode, "PPR", complete());
        failure(422, () -> clinical.putCard(outgoing, current.id(), forged));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ?",
                Integer.class, current.id()));

        addCard(episode, complete());
        var relabel = new HandoverClinicalService.CardInput(mutation(), episode, "TASK", complete());
        failure(422, () -> clinical.putCard(outgoing, current.id(), relabel));
        assertEquals("Ручне включення для синтетичної перевірки",
                jdbc.queryForObject("SELECT inclusion_reason FROM handover_patient_snapshots WHERE handover_id = ?",
                        String.class, current.id()));

        jdbc.update("UPDATE handover_patient_snapshots SET inclusion_reason = 'PPR' WHERE handover_id = ?", current.id());
        failure(422, () -> clinical.putCard(outgoing, current.id(), new HandoverClinicalService.CardInput(
                mutation(), episode, "Ручне включення для синтетичної перевірки", complete())));
        current = clinical.putCard(outgoing, current.id(), new HandoverClinicalService.CardInput(
                mutation(), episode, "PPR", complete()));
        assertEquals("PPR", jdbc.queryForObject("SELECT inclusion_reason FROM handover_patient_snapshots WHERE handover_id = ?",
                String.class, current.id()));
    }

    @Test
    void cardCannotUseIdentityReturnedForAnotherEpisode() {
        edit(false);
        UUID actual = episode();
        UUID requested = UUID.randomUUID();
        var substitutedReader = (HandoverEpisodeReader) id -> Optional.of(episodes.get(actual));
        var unsafeInput = new HandoverClinicalService.CardInput(mutation(), requested,
                "Ручна картка", complete());
        var scopedClinical = new HandoverClinicalService(core, jdbc, clock, () -> substitutedReader);
        failure(404, () -> scopedClinical.putCard(outgoing, current.id(), unsafeInput));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ?",
                Integer.class, current.id()));
    }

    private UUID episode() {
        UUID id = UUID.randomUUID();
        episodes.put(id, new HandoverEpisodeReader.Episode(id, 900001, department, UUID.randomUUID(), 1, "ACTIVE", "Demo", "1"));
        return id;
    }

    private Map<String, String> complete() {
        return HandoverClinicalContent.FIELDS.stream().collect(Collectors.toMap(key -> key, key -> "Не застосовується (синтетичний тест)."));
    }

    private HandoverClinicalService.Mutation mutation() {
        return new HandoverClinicalService.Mutation(UUID.randomUUID(), current.version(), current.revision());
    }

    private void addCard(UUID episode, Map<String, String> content) {
        current = clinical.putCard(outgoing, current.id(), new HandoverClinicalService.CardInput(
                mutation(), episode, "Ручне включення для синтетичної перевірки", content));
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
