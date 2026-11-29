package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;

import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import com.superhumans.shifthandover.domain.DailyShift;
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

class HandoverQueryServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-27T06:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final UUID department = UUID.randomUUID();
    private final HandoverService.Actor outgoing = new HandoverService.Actor(1, "DOCTOR");
    private final HandoverService.Actor incoming = new HandoverService.Actor(2, "DOCTOR");
    private final HandoverService.Actor outsider = new HandoverService.Actor(99, "DOCTOR");
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private HandoverService core;
    private TransactionTemplate tx;
    private HandoverQueryService service;
    private UUID handover;
    private UUID source;
    private LocalDate date;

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
        core = new HandoverService(jdbc, tx, clock,
                new ManualHandoverSourceGuard(jdbc, () -> null));
        service = new HandoverQueryService(core, jdbc, tx, clock);
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active, manages_assignments) "
                + "VALUES (?, 1, TRUE, TRUE), (?, 2, TRUE, FALSE)", department, department);
        handover = UUID.randomUUID();
        source = UUID.randomUUID();
        date = DailyShift.containing(NOW).date();
        Timestamp timestamp = Timestamp.from(NOW);
        jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, incoming_doctor_id, "
                        + "revision, version, status, created_at) VALUES (?, ?, ?, 1, 2, 1, 3, 'AWAITING_ACCEPTANCE', ?)",
                handover, department, date, timestamp);
        jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues) "
                + "VALUES (?, 1, 'Synthetic frozen handover', TRUE)", handover);
        jdbc.update("INSERT INTO handover_source_attestations (id, handover_id, revision, content_version, actor_id, "
                        + "reason, provenance, attested_at) VALUES (?, ?, 1, 0, 1, 'Manual reserve', 'Synthetic whole review', ?)",
                source, handover, timestamp);
        jdbc.update("UPDATE handovers SET source_attestation_id = ? WHERE id = ?", source, handover);
        jdbc.update("UPDATE handover_revisions SET frozen_at = ?, source_attestation_id = ? "
                + "WHERE handover_id = ? AND revision = 1", timestamp, source, handover);
        jdbc.update("INSERT INTO handover_recipient_source_acks (id, handover_id, revision, attestation_id, actor_id, "
                        + "assignment_epoch, acknowledged_at) VALUES (?, ?, 1, ?, 2, 0, ?)",
                UUID.randomUUID(), handover, source, timestamp);
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void currentReturnsRoleShiftProgressAndNeverCreatesAnything() {
        long before = count("handovers");
        var current = service.current(incoming, department).orElseThrow();
        assertEquals(handover, current.handover().handover().id());
        assertEquals("DOCTOR", current.role());
        assertEquals(date, current.shift().date());
        assertTrue(current.noImplicitCreation());
        assertTrue(current.progress().allowedActions().contains("ACCEPT"));
        assertEquals(before, count("handovers"));
        assertEquals(404, assertThrows(HandoverFailure.class, () -> service.current(incoming, UUID.randomUUID())).status());
    }

    @Test
    void listIsScopedFilteredSortedAndPaginatedWithoutImplicitCreation() {
        long before = count("handovers");
        var page = service.list(incoming, department, date.minusDays(1), date.plusDays(1),
                "AWAITING_ACCEPTANCE", 0, 20);
        assertEquals(1, page.total());
        assertEquals(handover, page.items().getFirst().id());
        assertTrue(service.list(incoming, department, date.plusDays(1), date.plusDays(2), null, 0, 20).items().isEmpty());
        assertEquals(0, service.list(incoming, department, null, null, "COMPLETED", 0, 20).total());
        assertEquals(before, count("handovers"));
        assertEquals(404, assertThrows(HandoverFailure.class, () -> service.list(outsider, department, null, null,
                null, 0, 20)).status());
        assertEquals(400, assertThrows(HandoverFailure.class, () -> service.list(incoming, department, date.plusDays(1),
                date, null, 0, 20)).status());
    }

    @Test
    void unfinishedPastHandoverStaysVisibleWithItsTrueStatusAndIsNeverAutoCompleted() {
        UUID past = UUID.randomUUID();
        Timestamp timestamp = Timestamp.from(NOW);
        jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, incoming_doctor_id, "
                        + "revision, version, status, created_at) VALUES (?, ?, ?, 1, 2, 1, 4, 'RETURNED', ?)",
                past, department, date.minusDays(1), timestamp);
        jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues) "
                + "VALUES (?, 1, 'Synthetic unfinished previous shift', FALSE)", past);
        var page = service.list(incoming, department, date.minusDays(2), date, "RETURNED", 0, 20);
        assertEquals(1, page.total());
        assertEquals(past, page.items().getFirst().id());
        assertEquals("RETURNED", page.items().getFirst().status());
        assertEquals("RETURNED", jdbc.queryForObject("SELECT status FROM handovers WHERE id = ?", String.class, past));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_confirmations WHERE handover_id = ?",
                Integer.class, past));
        assertEquals(handover, service.current(incoming, department).orElseThrow().handover().handover().id());
    }

    @Test
    void progressIsPersonalConservativeAndReportsManualFrozenSource() {
        var progress = service.progress(incoming, handover);
        assertEquals(0, progress.reviewProgress().totalCards());
        assertEquals(0, progress.reviewProgress().unreviewedCards());
        assertTrue(progress.reviewProgress().sourceAcknowledged());
        assertTrue(progress.allowedActions().contains("ACCEPT"));
        assertTrue(progress.blockingReasons().isEmpty());
        assertEquals("MANUAL_FROZEN", progress.dataFreshness().status());
        assertTrue(progress.dataFreshness().manual());
        assertEquals("MANUAL_FALLBACK", progress.dataFreshness().sourceType());
        assertEquals(source, progress.dataFreshness().sourceAttestationId());
        assertEquals(NOW, progress.dataFreshness().attestedAt());
        assertEquals(NOW, progress.dataFreshness().frozenAt());

        var own = service.progress(outgoing, handover);
        assertFalse(own.reviewProgress().sourceAcknowledged());
        assertFalse(own.allowedActions().contains("ACCEPT"));
        assertTrue(own.allowedActions().contains("NO_SHOW"));
        assertEquals(404, assertThrows(HandoverFailure.class, () -> service.progress(outsider, handover)).status());
    }

    @Test
    void noShowAndStaleManualSourceBecomeExplicitBlockingReasonsNotFabricatedFreshness() {
        jdbc.update("UPDATE handovers SET no_show = TRUE WHERE id = ?", handover);
        var noShow = service.progress(incoming, handover);
        assertFalse(noShow.allowedActions().contains("ACCEPT"));
        assertTrue(noShow.blockingReasons().stream().anyMatch(value -> value.code().equals("HANDOVER_RECIPIENT_UNRESOLVED")));

        jdbc.update("UPDATE handovers SET no_show = FALSE, content_version = content_version + 1 WHERE id = ?", handover);
        var current = service.progress(incoming, handover);
        assertFalse(current.allowedActions().contains("ACCEPT"));
        assertTrue(current.blockingReasons().stream().anyMatch(value -> value.code().equals("HANDOVER_SOURCE_CHANGED")));
    }

    @Test
    void incompleteDraftAndUnavailableEpisodeSourceDoNotGetConfirmation() {
        UUID draft = UUID.randomUUID();
        jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, incoming_doctor_id, "
                        + "revision, version, status, created_at) VALUES (?, ?, ?, 1, 2, 1, 1, 'DRAFT', ?)",
                draft, department, date.plusDays(1), Timestamp.from(NOW));
        jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues) "
                + "VALUES (?, 1, '', FALSE)", draft);
        var progress = service.progress(incoming, draft);
        assertFalse(progress.allowedActions().contains("ACCEPT"));
        assertEquals("UNVERIFIED", progress.dataFreshness().status());
        assertTrue(progress.blockingReasons().stream().anyMatch(value -> value.code().equals("HANDOVER_COMPLETENESS_REQUIRED")));
    }

    @Test
    void canonicalHistoryIsScopeCheckedPagedAndContainsNoClinicalAttachment() {
        assertEquals(0, service.history(incoming, handover, 0, 20).total());
        jdbc.update("INSERT INTO handover_events (id, handover_id, revision, actor_id, actor_role, action, reason, occurred_at) "
                        + "VALUES (?, ?, 1, 1, 'DOCTOR', 'SUBMIT', 'Synthetic event', ?)",
                UUID.randomUUID(), handover, Timestamp.from(NOW));
        var history = service.history(incoming, handover, 0, 20);
        assertEquals(1, history.total());
        assertEquals("SUBMIT", history.items().getFirst().action());
        assertEquals(1, history.items().getFirst().actorId());
        assertEquals("Synthetic event", history.items().getFirst().reason());
        assertEquals(NOW, history.items().getFirst().occurredAt());
        assertEquals(400, assertThrows(HandoverFailure.class, () -> service.history(incoming, handover, 0, 101)).status());
        assertEquals(404, assertThrows(HandoverFailure.class, () -> service.history(outsider, handover, 0, 20)).status());
    }

    @Test
    void prescriptionListStripMirrorsTheLatestHandoverWithoutTouchingSources() {
        UUID listId = UUID.randomUUID();
        UUID draft = UUID.randomUUID();
        Timestamp timestamp = Timestamp.from(NOW);
        jdbc.update("INSERT INTO handover_departments (department_id, name, parent_name, updated_at, updated_by, "
                        + "mis_department_id) VALUES (?, 'Хірургія', NULL, ?, 1, 19)", department, timestamp);
        jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, incoming_doctor_id, "
                        + "revision, version, status, created_at) VALUES (?, ?, ?, 1, 2, 1, 1, 'DRAFT', ?)",
                draft, department, date.minusDays(1), timestamp);
        jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues) "
                + "VALUES (?, 1, 'Synthetic draft', TRUE)", draft);
        jdbc.update("INSERT INTO handover_patient_snapshots (id, handover_id, revision, episode_id, patient_id, "
                        + "department_id, episode_version, episode_status, inclusion_reason, content, "
                        + "prescription_list_id, prescription_snapshot, prescription_list_version) "
                        + "VALUES (?, ?, 1, NULL, 1001, ?, 0, 'ACTIVE', 'Active prescription list', '{}', ?, '{}', 1)",
                UUID.randomUUID(), draft, department, listId);
        long snapshotsBefore = count("handover_patient_snapshots");

        var strip = scoped(new StubDirectory(listId, 19L)).forPrescriptionList(incoming, listId).orElseThrow();

        assertEquals(listId, strip.prescriptionListId());
        assertEquals(19L, strip.misDepartmentId());
        assertEquals(department, strip.departmentId());
        assertEquals("Хірургія", strip.departmentName());
        assertEquals(1, strip.handovers());
        assertEquals(draft, strip.handoverId());
        assertEquals("DRAFT", strip.status());
        assertEquals(date.minusDays(1), strip.incomingDate());
        assertEquals("INCOMING", strip.role());
        assertNull(strip.submittedAt());
        assertNull(strip.acceptedAt());
        assertNull(strip.outgoingDoctor());
        assertNull(strip.incomingDoctor());
        assertEquals(NOW, strip.measuredAt());
        assertEquals(snapshotsBefore, count("handover_patient_snapshots"));
    }

    @Test
    void prescriptionListStripReportsAMappedListThatNoHandoverIncludedYet() {
        UUID listId = UUID.randomUUID();
        Timestamp timestamp = Timestamp.from(NOW);
        jdbc.update("INSERT INTO handover_departments (department_id, name, parent_name, updated_at, updated_by, "
                        + "mis_department_id) VALUES (?, 'Реабілітація', NULL, ?, 1, 37)", department, timestamp);

        var strip = scoped(new StubDirectory(listId, 37L)).forPrescriptionList(outgoing, listId).orElseThrow();

        assertEquals(37L, strip.misDepartmentId());
        assertEquals("Реабілітація", strip.departmentName());
        assertEquals(0, strip.handovers());
        assertNull(strip.handoverId());
        assertNull(strip.status());
        assertNull(strip.role());
        assertEquals(NOW, strip.measuredAt());
    }

    @Test
    void prescriptionListStripHidesItselfWithoutDepartmentScopeOrMappedDepartment() {
        UUID foreignList = UUID.randomUUID();
        UUID unmappedList = UUID.randomUUID();
        Timestamp timestamp = Timestamp.from(NOW);
        jdbc.update("INSERT INTO handover_departments (department_id, name, parent_name, updated_at, updated_by, "
                        + "mis_department_id) VALUES (?, 'Хірургія', NULL, ?, 1, 19)", department, timestamp);

        assertTrue(scoped(new StubDirectory(foreignList, 19L))
                .forPrescriptionList(outsider, foreignList).isEmpty());
        assertTrue(scoped(new StubDirectory(unmappedList, 999L))
                .forPrescriptionList(outgoing, unmappedList).isEmpty());
    }

    @Test
    void prescriptionListStripRejectsUnknownListsAndAnUnavailableDirectory() {
        UUID listId = UUID.randomUUID();
        var failure = assertThrows(HandoverFailure.class,
                () -> scoped(new StubDirectory(UUID.randomUUID(), 19L)).forPrescriptionList(outgoing, listId));
        assertEquals(404, failure.status());
        assertEquals("NOT_FOUND", failure.code());

        var unavailable = assertThrows(HandoverFailure.class,
                () -> service.forPrescriptionList(outgoing, listId));
        assertEquals(503, unavailable.status());
        assertEquals("HANDOVER_SOURCES_UNAVAILABLE", unavailable.code());
    }

    private HandoverQueryService scoped(HandoverPrescriptionDirectory directory) {
        return new HandoverQueryService(core, jdbc, tx, clock, () -> null, () -> directory, null);
    }

    /** Test double for the read-only medication-sheet contract; it never writes. */
    private record StubDirectory(UUID listId, long departmentId) implements HandoverPrescriptionDirectory {
        @Override
        public List<ListRef> listActiveByDepartment(long misDepartmentId) {
            return List.of();
        }

        @Override
        public Optional<ListSnapshot> load(UUID requested) {
            if (!listId.equals(requested)) {
                return Optional.empty();
            }
            return Optional.of(new ListSnapshot(listId, 1001L, "Синтетичний Пацієнт", departmentId, null,
                    "Листок призначень", "Active", 1, List.of()));
        }
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }
}
