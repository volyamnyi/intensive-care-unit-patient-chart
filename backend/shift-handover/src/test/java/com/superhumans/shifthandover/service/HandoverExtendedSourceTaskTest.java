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

/** Handover sources are prescription lists only; ICU episodes are not part of this module. */
class HandoverExtendedSourceTaskTest {
    private static final Instant NOW = Instant.parse("2026-11-27T06:00:00Z");
    private static final long MIS_DEPARTMENT = 19L;
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private HandoverService core;
    private HandoverSourceEventService sources;
    private HandoverTaskService tasks;
    private StubHandoverPrescriptionDirectory directory;
    private UUID handover;
    private UUID department;
    private UUID listId;
    private final HandoverService.Actor actor = new HandoverService.Actor(1, "DOCTOR");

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
        directory = new StubHandoverPrescriptionDirectory();
        listId = UUID.randomUUID();
        directory.add(listId, 900001, MIS_DEPARTMENT, "Saved", 1);
        core = new HandoverService(jdbc, tx, clock, new ManualHandoverSourceGuard(jdbc, () -> directory),
                () -> directory);
        department = UUID.randomUUID();
        var policy = new HandoverMaterialityService(core, jdbc, tx, clock);
        sources = new HandoverSourceEventService(core,
                new HandoverSourceChangeService(core, jdbc, tx, clock), jdbc, tx, clock, policy, () -> directory);
        policy.configure(new HandoverService.Actor(9, "ADMINISTRATOR"),
                new HandoverMaterialityService.Decision(UUID.randomUUID(), "synthetic", "LIST_CHANGED", department,
                        true, "Synthetic owner decision for source regression"));
        policy.configure(new HandoverService.Actor(9, "ADMINISTRATOR"),
                new HandoverMaterialityService.Decision(UUID.randomUUID(), "MANUAL_PPR", "PPR_ADDED", department,
                        true, "Synthetic owner decision for PPR addition"));
        policy.configure(new HandoverService.Actor(9, "ADMINISTRATOR"),
                new HandoverMaterialityService.Decision(UUID.randomUUID(), "MANUAL_PPR", "PPR_REMOVED", department,
                        true, "Synthetic owner decision for PPR removal"));
        tasks = new HandoverTaskService(core, jdbc, tx, clock, () -> directory);
        handover = UUID.randomUUID();
        jdbc.update("INSERT INTO handover_departments (department_id, name, mis_department_id, updated_at, updated_by) "
                + "VALUES (?, 'Синтетичне відділення', ?, ?, 1)", department, MIS_DEPARTMENT, Timestamp.from(NOW));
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
        var alteredPayload = new HandoverSourceEventService.SourceEvent(handover, null, null, "synthetic",
                "event-1", "source-1", 4, "CHANGED", NOW.minusSeconds(10), null, "Synthetic source",
                null, null, null, false, "RECEIVED", "{\"changed\":true}");
        assertEquals(409, assertThrows(HandoverFailure.class,
                () -> sources.ingest(actor, alteredPayload)).status());
        var alteredReason = new HandoverSourceEventService.SourceEvent(handover, null, null, "synthetic",
                "event-1", "source-1", 4, "CHANGED", NOW.minusSeconds(10), null, "Different reason",
                null, null, null, false, "RECEIVED", "{}");
        assertEquals(409, assertThrows(HandoverFailure.class,
                () -> sources.ingest(actor, alteredReason)).status());
        var alteredStatus = new HandoverSourceEventService.SourceEvent(handover, null, null, "synthetic",
                "event-1", "source-1", 4, "CHANGED", NOW.minusSeconds(10), null, "Synthetic source",
                null, null, null, false, "APPLIED", "{}");
        assertEquals(409, assertThrows(HandoverFailure.class,
                () -> sources.ingest(actor, alteredStatus)).status());
        var invalidStatus = new HandoverSourceEventService.SourceEvent(handover, null, null, "synthetic",
                "event-2", "source-2", 5, "CHANGED", NOW, null, null, null, null, null,
                false, "DELIVERED", "{}");
        assertEquals(400, assertThrows(HandoverFailure.class,
                () -> sources.ingest(actor, invalidStatus)).status());
        assertEquals("{}", jdbc.queryForObject(
                "SELECT payload FROM handover_source_events WHERE id = ?", String.class, first.id()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_events", Integer.class));
        assertEquals(404, assertThrows(HandoverFailure.class, () -> sources.ingest(
                new HandoverService.Actor(99, "DOCTOR"), event)).status());
    }

    @Test
    void onlyExplicitlyApprovedMaterialEventTypesBlockAndMissingRuleIsNeverGuessed() {
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var policy = new HandoverMaterialityService(core, jdbc, tx, clock);
        var changes = new HandoverSourceChangeService(core, jdbc, tx, clock);
        var classified = new HandoverSourceEventService(core, changes, jdbc, tx, clock, policy);
        var event = new HandoverSourceEventService.SourceEvent(handover, null, null, "synthetic", "policy-1",
                "policy-source-1", 1, "CHANGED", NOW, null, null, null, null, null, false, "RECEIVED", "{}");
        classified.ingest(actor, event);
        assertEquals(0, changes.pendingCount(handover, 1));
        assertEquals("RULE_NOT_CONFIGURED", jdbc.queryForObject(
                "SELECT materiality_policy FROM handover_source_events WHERE event_key = 'policy-1'", String.class));
        var decision = new HandoverMaterialityService.Decision(UUID.randomUUID(), "synthetic", "CHANGED", department,
                true, "Synthetic clinical-owner decision reference");
        var admin = new HandoverService.Actor(9, "ADMINISTRATOR");
        var rule = policy.configure(admin, decision);
        assertEquals(rule, policy.configure(admin, decision));
        assertEquals(403, assertThrows(HandoverFailure.class, () -> policy.configure(actor, decision)).status());
        var material = new HandoverSourceEventService.SourceEvent(handover, null, null, "synthetic", "policy-2",
                "policy-source-2", 2, "CHANGED", NOW, null, null, null, null, null, false, "RECEIVED", "{}");
        classified.ingest(actor, material);
        assertEquals(1, changes.pendingCount(handover, 1));
        var notMaterial = policy.configure(admin, new HandoverMaterialityService.Decision(UUID.randomUUID(),
                "synthetic", "TECHNICAL", department, false, "Synthetic owner-approved non-material rule"));
        assertTrue(!notMaterial.material());
        classified.ingest(actor, new HandoverSourceEventService.SourceEvent(handover, null, null, "synthetic", "policy-3",
                "policy-source-3", 3, "TECHNICAL", NOW, null, null, null, null, null, false, "RECEIVED", "{}"));
        assertEquals(1, changes.pendingCount(handover, 1));
        assertEquals(5, jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_materiality_decisions", Integer.class));
    }

    @Test
    void sourceEventCannotAttachForeignListOrPatientToHandover() {
        insertCard(handover, 1, listId, 900001, "PPR");
        var input = new HandoverSourceEventService.SourceEvent(handover, listId, 900001L,
                "synthetic", "scope-event", "scope-1", 1, "LIST_CHANGED", NOW, null,
                "Synthetic test", null, null, null, false, "RECEIVED", "{}");
        UUID foreignList = UUID.randomUUID();
        assertEquals(404, assertThrows(HandoverFailure.class, () -> sources.ingest(actor,
                new HandoverSourceEventService.SourceEvent(handover, foreignList, 900001L,
                        "synthetic", "foreign-list", "scope-2", 1, "LIST_CHANGED", NOW, null,
                        "Synthetic test", null, null, null, false, "RECEIVED", "{}"))).status());
        assertEquals(400, assertThrows(HandoverFailure.class, () -> sources.ingest(actor,
                new HandoverSourceEventService.SourceEvent(handover, null, 900001L,
                        "synthetic", "patient-only", "scope-3", 1, "LIST_CHANGED", NOW, null,
                        "Synthetic test", null, null, null, false, "RECEIVED", "{}"))).status());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_events", Integer.class));
        var first = sources.ingest(actor, input);
        assertEquals(409, assertThrows(HandoverFailure.class, () -> sources.ingest(actor,
                new HandoverSourceEventService.SourceEvent(handover, foreignList, 900001L,
                        "synthetic", "scope-event", "scope-1", 1, "LIST_CHANGED", NOW, null,
                        "Synthetic test", null, null, null, false, "RECEIVED", "{}"))).status());
        assertEquals(first.id(), sources.ingest(actor, input).id());
    }

    @Test
    void unconfiguredTransportNeverClaimsDeliveryOrAttempts() {
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        core.event(actor, handover, 1, "SYNTHETIC", null);
        var notifications = new HandoverNotificationService(core, jdbc, tx, clock,
                new UnconfiguredHandoverNotificationTransport());
        assertFalse(notifications.processPending(10).transportConfigured());
        var notification = notifications.list(actor, handover).getFirst();
        assertEquals("PENDING", notification.status());
        assertEquals(0, notification.attempts());
        assertNull(notification.deliveredAt());
        assertEquals(404, assertThrows(HandoverFailure.class,
                () -> notifications.retry(actor, handover, notification.eventId())).status());
    }

    @Test
    void listPprAfterSubmitDoesNotRewriteFrozenRevisionAndAppearsInNewRevision() {
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        var ppr = new HandoverListPprService(core, jdbc, tx, Clock.fixed(NOW, ZoneOffset.UTC), () -> directory);
        jdbc.update("UPDATE handovers SET status = 'AWAITING_ACCEPTANCE' WHERE id = ?", handover);
        ppr.change(actor, listId, new HandoverListPprService.Change(UUID.randomUUID(), 0, true,
                "Synthetic PPR after submit", department));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ? "
                + "AND revision = 1", Integer.class, handover));
        sources.ingest(actor, new HandoverSourceEventService.SourceEvent(handover, listId, 900001L,
                "MANUAL_PPR", "ppr-after-submit", "ppr-source-1", 1, "PPR_ADDED", NOW, null,
                "Synthetic PPR after submit", null, null, null, false, "RECEIVED", "{}"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_changes WHERE handover_id = ? "
                + "AND revision = 1 AND status = 'PENDING'", Integer.class, handover));
        var result = core.execute(actor, handover, new HandoverService.Command(UUID.randomUUID(), 0, 1,
                "WITHDRAW", null, false, false, false, "Process new PPR"));
        assertEquals(2, result.revision());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ? "
                + "AND revision = 2 AND prescription_list_id = ?", Integer.class, handover, listId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ? "
                + "AND revision = 1", Integer.class, handover));
    }

    @Test
    void pprSourceStateIsRetainedForAnExplicitlyCreatedFutureHandover() {
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        var ppr = new HandoverListPprService(core, jdbc, tx, Clock.fixed(NOW, ZoneOffset.UTC), () -> directory);
        jdbc.update("UPDATE handovers SET status = 'COMPLETED', accepted_at = ? WHERE id = ?", Timestamp.from(NOW), handover);
        ppr.change(actor, listId, new HandoverListPprService.Change(UUID.randomUUID(), 0, true,
                "Synthetic retained source", department));
        jdbc.update("UPDATE handover_department_members SET manages_assignments = TRUE WHERE department_id = ?", department);
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active) VALUES (?, 2, TRUE)", department);
        var next = core.create(actor, department, LocalDate.of(2026, 11, 28), 1, 2);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ? "
                + "AND prescription_list_id = ? AND inclusion_reason = 'PPR'", Integer.class, next.id(), listId));
        assertEquals("{}", jdbc.queryForObject("SELECT content FROM handover_patient_snapshots WHERE handover_id = ?",
                String.class, next.id()));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_confirmations WHERE handover_id = ?", Integer.class, next.id()));
    }

    @Test
    void pprAddedAfterFutureDraftExistsIncludesCardWithoutRewritingCompletedHandover() {
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        var ppr = new HandoverListPprService(core, jdbc, tx, Clock.fixed(NOW, ZoneOffset.UTC), () -> directory);
        jdbc.update("UPDATE handovers SET status = 'COMPLETED', accepted_at = ? WHERE id = ?", Timestamp.from(NOW), handover);
        jdbc.update("UPDATE handover_department_members SET manages_assignments = TRUE WHERE department_id = ?", department);
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active) VALUES (?, 2, TRUE)", department);
        var future = core.create(actor, department, LocalDate.of(2026, 11, 28), 1, 2);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ?",
                Integer.class, future.id()));

        ppr.change(actor, listId, new HandoverListPprService.Change(
                UUID.randomUUID(), 0, true, "Synthetic PPR for existing future draft", department));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ? "
                + "AND prescription_list_id = ? AND inclusion_reason = 'PPR'", Integer.class, future.id(), listId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ?",
                Integer.class, handover));
    }

    @Test
    void explicitListPprIncludesCardOnceAndRemovalPreservesCardAndEvidence() {
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        var ppr = new HandoverListPprService(core, jdbc, tx, Clock.fixed(NOW, ZoneOffset.UTC), () -> directory);
        UUID key = UUID.randomUUID();
        var activate = new HandoverListPprService.Change(key, 0, true, "Synthetic explicit doctor decision", department);
        var first = ppr.change(actor, listId, activate);
        assertEquals(1, first.sourceVersion());
        assertEquals(first, ppr.change(actor, listId, activate));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ?",
                Integer.class, handover));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_list_ppr_events", Integer.class));
        assertEquals(409, assertThrows(HandoverFailure.class, () -> ppr.change(actor, listId,
                new HandoverListPprService.Change(UUID.randomUUID(), 0, false, "Stale version", department))).status());
        ppr.change(actor, listId, new HandoverListPprService.Change(UUID.randomUUID(), 1, false,
                "Synthetic explicit removal", department));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ?",
                Integer.class, handover));
        assertEquals(2, ppr.history(actor, department, listId).size());
        assertEquals(404, assertThrows(HandoverFailure.class, () -> ppr.change(
                new HandoverService.Actor(99, "DOCTOR"), listId,
                new HandoverListPprService.Change(UUID.randomUUID(), 2, true, "Unauthorized", department))).status());
    }

    @Test
    void operationalCountsAreDepartmentScopedAndDoNotClaimClinicalCoverage() {
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        var queries = new HandoverQueryService(core, jdbc, tx, Clock.fixed(NOW, ZoneOffset.UTC));
        var data = queries.operations(actor, department);
        assertEquals(1, data.handovers());
        assertEquals(1, data.incomplete());
        assertEquals("UNAVAILABLE", data.clinicalCoverage());
        assertEquals("RULE_NOT_CONFIGURED", data.overdueRule());
        assertEquals(404, assertThrows(HandoverFailure.class,
                () -> queries.operations(new HandoverService.Actor(99, "DOCTOR"), department)).status());
    }

    @Test
    void sourceChangeBlocksAcceptAndSurvivesWithdrawalWithoutConfirmation() {
        insertCard(handover, 1, listId, 900001, "PPR");
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active) VALUES (?, 2, TRUE)", department);
        jdbc.update("UPDATE handovers SET status = 'AWAITING_ACCEPTANCE' WHERE id = ?", handover);
        sources.ingest(actor, new HandoverSourceEventService.SourceEvent(handover, listId, 900001L, "synthetic",
                "after-submit", "event-after-submit", 1, "LIST_CHANGED", NOW, null,
                "Synthetic source", null, null, null, false, "RECEIVED", "{}"));
        var incoming = new HandoverService.Actor(2, "DOCTOR");
        var accept = new HandoverService.Command(UUID.randomUUID(), 0, 1, "ACCEPT",
                null, false, true, false, null);
        HandoverFailure blocked = assertThrows(HandoverFailure.class, () -> core.execute(incoming, handover, accept));
        assertEquals("HANDOVER_SOURCE_CHANGED", blocked.code());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_confirmations", Integer.class));
        var returned = core.execute(actor, handover, new HandoverService.Command(UUID.randomUUID(), 0, 1,
                "WITHDRAW", null, false, false, false, "Review material change"));
        assertEquals(2, returned.revision());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_changes "
                + "WHERE handover_id = ? AND revision = 2 AND status = 'PENDING'", Integer.class, handover));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_changes "
                + "WHERE handover_id = ? AND revision = 1 AND status = 'PENDING'", Integer.class, handover));
    }

    @Test
    void nextShiftReplaysExactRequestAndRejectsChangedPayload() {
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        jdbc.update("UPDATE handover_department_members SET manages_assignments = TRUE WHERE department_id = ?", department);
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active) VALUES (?, 2, TRUE)", department);
        jdbc.update("UPDATE handovers SET status = 'COMPLETED', accepted_at = ? WHERE id = ?", Timestamp.from(NOW), handover);
        var service = new HandoverNextShiftService(core, jdbc, tx, clock);
        UUID key = UUID.randomUUID();
        var request = new HandoverNextShiftService.NextShiftRequest(key, 1, 0,
                LocalDate.of(2026, 11, 28), 1, 2, "Synthetic explicit next shift", java.util.List.of());
        var first = service.createNext(actor, handover, request);
        assertEquals(first, service.createNext(actor, handover, request));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_next_links", Integer.class));
        var changed = new HandoverNextShiftService.NextShiftRequest(key, 1, 0,
                LocalDate.of(2026, 11, 29), 1, 2, "Different", java.util.List.of());
        assertEquals(409, assertThrows(HandoverFailure.class,
                () -> service.createNext(actor, handover, changed)).status());
    }

    @Test
    void failedDeliveryIsNotRetriedAutomaticallyAndSuccessRequiresTransportResult() {
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        core.event(actor, handover, 1, "SYNTHETIC", null);
        var sends = new java.util.concurrent.atomic.AtomicInteger();
        HandoverNotificationTransport transport = new HandoverNotificationTransport() {
            public String name() { return "SYNTHETIC_TEST_ONLY"; }
            public boolean configured() { return true; }
            public DeliveryResult send(Message message) {
                return sends.incrementAndGet() == 1 ? DeliveryResult.failed("SYNTHETIC_FAILURE")
                        : DeliveryResult.deliveredNow();
            }
        };
        var notifications = new HandoverNotificationService(core, jdbc, tx, clock, transport);
        assertEquals(1, notifications.processPending(10).failed());
        assertEquals(0, notifications.processPending(10).processed());
        var failed = notifications.list(actor, handover).getFirst();
        assertEquals("FAILED", failed.status());
        assertNull(failed.deliveredAt());
        notifications.retry(actor, handover, failed.eventId());
        assertEquals(1, notifications.processPending(10).delivered());
        var delivered = notifications.list(actor, handover).getFirst();
        assertEquals("DELIVERED", delivered.status());
        assertEquals(2, delivered.attempts());
        assertEquals(NOW, delivered.deliveredAt());
        assertEquals(404, assertThrows(HandoverFailure.class,
                () -> notifications.retry(actor, handover, delivered.eventId())).status());
    }

    @Test
    void materialChangeInvalidatesAttestationAndDuplicateEventDoesNotDoubleCount() {
        var first = new HandoverSourceEventService.SourceEvent(handover, null, null, "synthetic", "newer", "source-2", 5,
                "LIST_CHANGED", NOW, null, "Synthetic source", null, null, null, false, "RECEIVED", "{}");
        sources.ingest(actor, first);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_changes WHERE status = 'PENDING'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT content_version FROM handovers WHERE id = ?", Integer.class, handover));
        sources.ingest(actor, first);
        assertEquals(1, jdbc.queryForObject("SELECT content_version FROM handovers WHERE id = ?", Integer.class, handover));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_changes", Integer.class));
    }

    @Test
    void listTaskIncludesNonPprPatientAndNextShiftCarriesSameTaskIdentity() {
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        UUID taskId = UUID.randomUUID();
        tasks.create(actor, handover, 1, new HandoverTaskService.TaskCreate(taskId, 900001L,
                "MANUAL", "Synthetic unfinished action", null, "Before next shift", "DOCTOR", "SCHEDULED", null, null,
                "Synthetic risk", listId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ? "
                + "AND prescription_list_id = ? AND inclusion_reason = 'TASK'", Integer.class, handover, listId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_ppr_flags", Integer.class));

        jdbc.update("UPDATE handover_department_members SET manages_assignments = TRUE WHERE department_id = ?", department);
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active) VALUES (?, 2, TRUE)", department);
        jdbc.update("UPDATE handovers SET status = 'COMPLETED', accepted_at = ? WHERE id = ?", Timestamp.from(NOW), handover);
        var next = new HandoverNextShiftService(core, jdbc, tx, Clock.fixed(NOW, ZoneOffset.UTC)).createNext(actor, handover,
                new HandoverNextShiftService.NextShiftRequest(UUID.randomUUID(), 1, 0, LocalDate.of(2026, 11, 28),
                        1, 2, "Carry unfinished task", java.util.List.of(taskId)));
        assertEquals(java.util.List.of(taskId), next.taskIds());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ? "
                + "AND prescription_list_id = ? AND inclusion_reason = 'TASK'", Integer.class, next.nextHandoverId(), listId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_tasks WHERE task_id = ? AND handover_id = ?",
                Integer.class, taskId, next.nextHandoverId()));
    }

    @Test
    void listTaskRejectsUnknownListWithoutPersistingTask() {
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        var taskService = new HandoverTaskService(core, jdbc, tx, Clock.fixed(NOW, ZoneOffset.UTC), () -> directory);
        var unknownList = new HandoverTaskService.TaskCreate(UUID.randomUUID(), 900001L,
                "MANUAL", "Synthetic action", null, "Before next shift", "DOCTOR", "SCHEDULED", null, null,
                "Synthetic risk", UUID.randomUUID());
        assertEquals(404, assertThrows(HandoverFailure.class,
                () -> taskService.create(actor, handover, 1, unknownList)).status());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_tasks WHERE handover_id = ?",
                Integer.class, handover));
    }

    @Test
    void stableTaskIdentityDoesNotRewriteSnapshotOrAutoCompleteHandover() {
        UUID taskId = UUID.randomUUID();
        var created = tasks.create(actor, handover, 1, new HandoverTaskService.TaskCreate(taskId, null,
                "synthetic", "Synthetic follow-up", NOW.plusSeconds(60), null, "DOCTOR", "SCHEDULED", null, null,
                "Synthetic risk", null));
        assertEquals(taskId, created.taskId());
        assertEquals(0, created.version());
        var replay = tasks.create(actor, handover, 1, new HandoverTaskService.TaskCreate(taskId, null,
                "synthetic", "Synthetic follow-up", NOW.plusSeconds(60), null, "DOCTOR", "SCHEDULED", null, null,
                "Synthetic risk", null));
        assertEquals(created, replay);
        var updated = tasks.update(actor, taskId, new HandoverTaskService.TaskUpdate(0, "IN_PROGRESS", null, "DOCTOR", null, null, "Synthetic risk"));
        assertEquals(1, updated.version());
        assertEquals("DRAFT", core.get(actor, handover).handover().status());
        assertEquals(2, jdbc.queryForObject("SELECT content_version FROM handovers WHERE id = ?", Integer.class, handover));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM handover_events WHERE handover_id = ? "
                + "AND action IN ('TASK_CREATED','TASK_CHANGED')", Integer.class, handover));
        assertEquals(1, tasks.openTasks(actor, handover, 1).size());
        assertEquals(409, assertThrows(HandoverFailure.class, () -> tasks.update(actor, taskId,
                new HandoverTaskService.TaskUpdate(0, "COMPLETED", null, "DOCTOR", null, null, "Synthetic risk"))).status());
    }

    private void insertCard(UUID handoverId, int revision, UUID list, long patientId, String inclusion) {
        jdbc.update("INSERT INTO handover_patient_snapshots (id, handover_id, revision, episode_id, prescription_list_id, "
                        + "patient_id, department_id, hospitalization_id, episode_version, episode_status, ward, bed, "
                        + "inclusion_reason, content, prescription_snapshot, prescription_list_version) "
                        + "VALUES (?, ?, ?, NULL, ?, ?, ?, NULL, 0, 'Saved', NULL, NULL, ?, '{}', '[]', 1)",
                UUID.randomUUID(), handoverId, revision, list, patientId, department, inclusion);
    }
}