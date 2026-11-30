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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Statistics provenance tripwire; H2 only, not a claim of clinical coverage. */
class HandoverStatisticsTest {
    private static final Instant NOW = Instant.parse("2026-11-27T06:00:00Z");
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private HandoverService core;
    private HandoverStatisticsService service;
    private UUID handover;
    private UUID department;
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
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        core = new HandoverService(jdbc, tx, clock, new ManualHandoverSourceGuard(jdbc));
        service = new HandoverStatisticsService(core, jdbc, tx, clock);
        department = UUID.randomUUID();
        handover = UUID.randomUUID();
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active) VALUES (?, 1, TRUE)",
                department);
        jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, incoming_doctor_id, "
                        + "revision, version, status, created_at) VALUES (?, ?, ?, 1, 2, 1, 0, 'DRAFT', ?)",
                handover, department, LocalDate.of(2026, 11, 28), Timestamp.from(NOW));
        jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues) "
                + "VALUES (?, 1, 'Synthetic', TRUE)", handover);
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void everyMeetingMetricCarriesExplicitProvenanceAndUnavailableIsNeverZero() {
        ppr(true);
        ppr(true);
        ppr(false);
        var summary = service.summary(actor, handover);
        assertEquals(department, summary.departmentId());
        assertEquals(NOW, summary.measuredAt());
        assertEquals(Instant.parse("2026-11-27T06:00:00Z"), summary.outgoingStart());
        assertEquals(Instant.parse("2026-11-28T06:00:00Z"), summary.outgoingEnd());
        assertEquals(java.util.List.of("PPR_ACTIVE_EPISODES", "NEW_HOSPITALIZATIONS", "DISCHARGES",
                "ICU_TRANSFERS", "ACTIVE_INPATIENT_EPISODES", "ICU_PATIENTS", "TEMPERATURE_OUT_OF_RANGE",
                "BP_OUT_OF_RANGE", "PAIN_OUT_OF_RANGE", "OTHER_ATTENTION"),
                summary.metrics().stream().map(HandoverStatisticsService.Metric::code).toList());
        var ppr = summary.metrics().getFirst();
        assertEquals(2L, ppr.value());
        assertEquals(HandoverStatisticsService.MEASURED, ppr.status());
        assertEquals(HandoverStatisticsService.PPR_REGISTRY, ppr.source());
        for (var metric : summary.metrics().subList(1, summary.metrics().size())) {
            assertNull(metric.value(), "Unavailable metric must not present a numeric value");
            assertTrue(java.util.Set.of(HandoverStatisticsService.UNAVAILABLE,
                    HandoverStatisticsService.RULE_NOT_CONFIGURED).contains(metric.status()), metric.code());
            assertEquals(HandoverStatisticsService.NO_ADAPTER, metric.source());
            assertFalse(metric.note().isBlank());
        }
        assertEquals(HandoverStatisticsService.UNAVAILABLE,
                metric(summary, "ICU_PATIENTS").status());
        assertEquals(HandoverStatisticsService.UNAVAILABLE,
                metric(summary, "TEMPERATURE_OUT_OF_RANGE").status());
        assertEquals(HandoverStatisticsService.UNAVAILABLE,
                metric(summary, "ICU_TRANSFERS").status());
    }

    @Test
    void summaryIsDepartmentScopedAndNeverInventsMissingClinicalCounts() {
        var empty = service.summary(actor, handover);
        assertEquals(0L, empty.metrics().getFirst().value(), "Local registry may legitimately be empty");
        assertEquals(404, assertThrows(HandoverFailure.class,
                () -> service.summary(new HandoverService.Actor(99, "DOCTOR"), handover)).status());
        var foreign = UUID.randomUUID();
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active) VALUES (?, 1, TRUE)",
                foreign);
        ppr(true);
        assertEquals(1L, service.summary(actor, handover).metrics().getFirst().value());
        var other = UUID.randomUUID();
        jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, incoming_doctor_id, "
                        + "revision, version, status, created_at) VALUES (?, ?, ?, 1, 2, 1, 0, 'DRAFT', ?)",
                other, foreign, LocalDate.of(2026, 11, 28), Timestamp.from(NOW));
        jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues) "
                + "VALUES (?, 1, 'Synthetic', TRUE)", other);
        // The other department has no PPR rows of its own; the first department's flag is not leaked.
        assertEquals(0L, service.summary(actor, other).metrics().getFirst().value());
    }

    @Test
    void planBaselineCoversExplicitPprOnlyAndDepartmentRuleOverridesIt() {
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        var policy = new HandoverMaterialityService(core, jdbc, tx, Clock.fixed(NOW, ZoneOffset.UTC));
        assertEquals("PLAN_BASELINE", policy.classify(department, "MANUAL_PPR", "PPR_ADDED"));
        assertEquals("PLAN_BASELINE", policy.classify(department, "MANUAL_PPR", "PPR_REMOVED"));
        assertEquals(HandoverMaterialityService.RULE_NOT_CONFIGURED,
                policy.classify(department, "MANUAL_PPR", "OTHER_CHANGE"));
        assertEquals(HandoverMaterialityService.RULE_NOT_CONFIGURED,
                policy.classify(department, "EXTERNAL", "PPR_ADDED"));
        var admin = new HandoverService.Actor(9, "ADMINISTRATOR");
        policy.configure(admin, new HandoverMaterialityService.Decision(UUID.randomUUID(), "MANUAL_PPR",
                "PPR_ADDED", department, false, "Synthetic owner override of the plan baseline"));
        assertEquals("NOT_MATERIAL", policy.classify(department, "MANUAL_PPR", "PPR_ADDED"));
        assertEquals("PLAN_BASELINE", policy.classify(department, "MANUAL_PPR", "PPR_REMOVED"));
        assertEquals("PLAN_BASELINE", policy.classify(UUID.randomUUID(), "MANUAL_PPR", "PPR_ADDED"));
        assertEquals(1, policy.list(admin, department).size());
        assertEquals(404, assertThrows(HandoverFailure.class,
                () -> policy.list(new HandoverService.Actor(99, "DOCTOR"), department)).status());
    }

    @Test
    void manualFallbackKeepsAuthorAndProvenanceAndValidatesWritersAndValues() {
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        var attestation = new HandoverStatisticsService.Attestation(UUID.randomUUID(), "DISCHARGES", 3,
                NOW.minusSeconds(3600), "Synthetic ward journal page 2", "Explicit manual count");
        var first = service.attest(actor, handover, attestation);
        assertEquals(actor.id(), first.authorId());
        assertEquals("DOCTOR", first.authorRole());
        assertEquals(attestation.provenance(), first.provenance());
        assertEquals(first, service.attest(actor, handover, attestation));
        assertEquals(409, assertThrows(HandoverFailure.class, () -> service.attest(actor, handover,
                new HandoverStatisticsService.Attestation(attestation.requestKey(), "DISCHARGES", 4,
                        attestation.asOf(), attestation.provenance(), attestation.reason()))).status());
        var metric = metric(service.summary(actor, handover), "DISCHARGES");
        assertEquals(3L, metric.value());
        assertEquals(HandoverStatisticsService.MANUAL_ATTESTED, metric.status());
        assertEquals(HandoverStatisticsService.MANUAL_ATTESTED, metric.source());
        assertEquals(attestation.provenance(), metric.provenance());
        assertEquals(actor.id(), metric.authorId());
        assertFalse(metric.note().isBlank());
        assertEquals(400, assertThrows(HandoverFailure.class, () -> service.attest(actor, handover,
                new HandoverStatisticsService.Attestation(UUID.randomUUID(), "UNKNOWN_METRIC", 1, NOW,
                        "Synthetic", "Unknown metric"))).status());
        assertEquals(400, assertThrows(HandoverFailure.class, () -> service.attest(actor, handover,
                new HandoverStatisticsService.Attestation(UUID.randomUUID(), "DISCHARGES", -1, NOW,
                        "Synthetic", "Negative"))).status());
        assertEquals(400, assertThrows(HandoverFailure.class, () -> service.attest(actor, handover,
                new HandoverStatisticsService.Attestation(UUID.randomUUID(), "DISCHARGES", 1, NOW,
                        " ", "Blank provenance"))).status());
        assertEquals(404, assertThrows(HandoverFailure.class,
                () -> service.attest(new HandoverService.Actor(99, "DOCTOR"), handover, attestation)).status());
        var adminAttestation = new HandoverStatisticsService.Attestation(UUID.randomUUID(), "DISCHARGES", 5, NOW,
                "Synthetic administrator provenance", "Administrator acts without additional authority");
        var adminView = service.attest(new HandoverService.Actor(10, "ADMINISTRATOR"), handover, adminAttestation);
        assertEquals(10, adminView.authorId());
        assertEquals("ADMINISTRATOR", adminView.authorRole());
        assertEquals(5L, metric(service.summary(actor, handover), "DISCHARGES").value());
        var icu = service.attest(actor, handover, new HandoverStatisticsService.Attestation(UUID.randomUUID(),
                "ICU_PATIENTS", 2, NOW, "Synthetic ICU register", "Manual huddle count"));
        assertEquals("ICU_PATIENTS", icu.metricCode());
        assertEquals(2L, metric(service.summary(actor, handover), "ICU_PATIENTS").value());
    }

    private HandoverStatisticsService.Metric metric(HandoverStatisticsService.Summary summary, String code) {
        return summary.metrics().stream().filter(metric -> code.equals(metric.code())).findFirst().orElseThrow();
    }

    private int pprSequence;

    private void ppr(boolean active) {
        UUID list = UUID.randomUUID();
        long patientId = 900001 + pprSequence++;
        jdbc.update("INSERT INTO handover_list_ppr_flags (prescription_list_id, department_id, patient_id, "
                        + "list_version, status, active, source_version, reason, actor_id, recorded_at) "
                        + "VALUES (?, ?, ?, 1, 'Saved', ?, 1, 'Synthetic', 1, ?)",
                list, department, patientId, active, Timestamp.from(NOW));
    }
}
