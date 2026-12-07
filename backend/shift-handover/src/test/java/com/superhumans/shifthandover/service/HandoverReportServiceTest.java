package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Timestamp;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class HandoverReportServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-27T06:00:00Z");
    private final UUID department = UUID.randomUUID();
    private final UUID handover = UUID.randomUUID();
    private final UUID source = UUID.randomUUID();
    private final HandoverService.Actor actor = new HandoverService.Actor(1, "DOCTOR");
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private HandoverReportService service;
    private HandoverService core;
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
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        core = new HandoverService(jdbc, tx, Clock.fixed(NOW, ZoneOffset.UTC),
                new ManualHandoverSourceGuard(jdbc), HandoverAuditFixture.silent());
        service = new HandoverReportService(core, jdbc, tx, Clock.fixed(NOW, ZoneOffset.UTC),
                HandoverAuditFixture.recording(events));
        this.tx = tx;
        Timestamp timestamp = Timestamp.from(NOW);
        String summary = "Synthetic confirmed handover / not clinical instruction. " + "Довгий текст ".repeat(100);
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active) VALUES (?, 1, TRUE), (?, 2, TRUE)",
                department, department);
        jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, incoming_doctor_id, "
                        + "revision, version, status, created_at, accepted_at) VALUES (?, ?, ?, 1, 2, 1, 4, 'COMPLETED', ?, ?)",
                handover, department, LocalDate.of(2026, 11, 27), timestamp, timestamp);
        jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues, frozen_at) "
                + "VALUES (?, 1, ?, TRUE, ?)", handover, summary, timestamp);
        jdbc.update("INSERT INTO handover_source_attestations (id, handover_id, revision, content_version, actor_id, "
                        + "reason, provenance, attested_at) VALUES (?, ?, 1, 0, 1, 'Manual reserve', 'Synthetic whole review', ?)",
                source, handover, timestamp);
        jdbc.update("UPDATE handovers SET source_attestation_id = ? WHERE id = ?", source, handover);
        jdbc.update("UPDATE handover_revisions SET source_attestation_id = ? WHERE handover_id = ? AND revision = 1", source, handover);
        jdbc.update("INSERT INTO handover_confirmations (id, handover_id, revision, side, actor_id, actor_role, "
                        + "replaced_doctor_id, administrative, confirmed_at) VALUES (?, ?, 1, 'OUTGOING', 1, 'DOCTOR', 1, FALSE, ?), "
                        + "(?, ?, 1, 'INCOMING', 2, 'DOCTOR', 2, FALSE, ?)",
                UUID.randomUUID(), handover, timestamp, UUID.randomUUID(), handover, timestamp);
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void createsImmutableConcreteRevisionPdfWithAuditAndStableRetry() {
        UUID key = UUID.randomUUID();
        int version = core.get(actor, handover).handover().version();
        var request = new HandoverReportService.ReportRequest(key, 1, List.of());
        var created = service.create(actor, handover, request);
        assertTrue(created.pdfLength() > 100);
        assertEquals(64, created.pdfSha256().length());
        assertEquals(1, created.revision());
        assertEquals(1, created.originalRevision());
        assertTrue(created.includedAmendments().isEmpty());
        assertEquals(version, core.get(actor, handover).handover().version());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_reports", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_events WHERE action = 'REPORT_GENERATED'", Integer.class));
        assertEquals(1, events.stream().filter(event -> "handover.report.generate".equals(event.action())).count());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_notifications", Integer.class));

        byte[] pdf = service.download(actor, handover, created.id()).pdf();
        assertEquals('%', pdf[0]);
        assertEquals('P', pdf[1]);
        assertEquals('D', pdf[2]);
        assertEquals('F', pdf[3]);
        assertTrue(new String(pdf, java.nio.charset.StandardCharsets.ISO_8859_1).contains("%%EOF"));
        assertEquals(created, service.create(actor, handover, request));
        assertEquals(created, service.get(actor, handover, created.id()));
        assertEquals(1, service.list(actor, handover, 0, 20).total());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_reports", Integer.class));
        assertEquals(409, assertThrows(HandoverFailure.class, () -> service.create(actor, handover,
                new HandoverReportService.ReportRequest(key, 1, List.of(UUID.randomUUID())))).status());
    }

    @Test
    void onlyExplicitAcknowledgedMatchingAmendmentsCanBeIncluded() {
        UUID included = acknowledgedAmendment("Included synthetic correction", "ACKNOWLEDGED");
        UUID draft = acknowledgedAmendment("Not included draft", "DRAFT");
        var created = service.create(actor, handover, new HandoverReportService.ReportRequest(UUID.randomUUID(), 1, List.of(included)));
        assertEquals(List.of(included), created.includedAmendments());
        assertEquals(422, assertThrows(HandoverFailure.class, () -> service.create(actor, handover,
                new HandoverReportService.ReportRequest(UUID.randomUUID(), 1, List.of(draft)))).status());
        assertEquals(422, assertThrows(HandoverFailure.class, () -> service.create(actor, handover,
                new HandoverReportService.ReportRequest(UUID.randomUUID(), 1, List.of(UUID.randomUUID())))).status());
        assertEquals(400, assertThrows(HandoverFailure.class, () -> service.create(actor, handover,
                new HandoverReportService.ReportRequest(UUID.randomUUID(), 1, null))).status());
        assertEquals(400, assertThrows(HandoverFailure.class, () -> service.create(actor, handover,
                new HandoverReportService.ReportRequest(UUID.randomUUID(), 1, List.of(included, included)))).status());
    }

    @Test
    void mandatoryAuditAndArtifactFailureRollsBackWholeReportAndAllowsRetry() {
        JdbcTemplate broken = org.mockito.Mockito.spy(jdbc);
        org.mockito.Mockito.doThrow(new IllegalStateException("Synthetic artifact journal failure")).when(broken)
                .update(org.mockito.ArgumentMatchers.startsWith("INSERT INTO handover_reports"),
                        org.mockito.ArgumentMatchers.any(Object[].class));
        var failing = new HandoverReportService(core, broken, tx, Clock.fixed(NOW, ZoneOffset.UTC), HandoverAuditFixture.silent());
        UUID key = UUID.randomUUID();
        var request = new HandoverReportService.ReportRequest(key, 1, List.of());
        assertThrows(IllegalStateException.class, () -> failing.create(actor, handover, request));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_reports", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_events WHERE action = 'REPORT_GENERATED'", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_notifications", Integer.class));
        assertEquals(1, service.create(actor, handover, request).revision());
    }

    @Test
    void unconfirmedRevisionAndCrossParentOrUnscopedAccessCannotCreateReport() {
        UUID other = UUID.randomUUID();
        assertEquals(404, assertThrows(HandoverFailure.class, () -> service.create(actor, handover,
                new HandoverReportService.ReportRequest(UUID.randomUUID(), 99, List.of()))).status());
        assertEquals(404, assertThrows(HandoverFailure.class, () -> service.create(
                new HandoverService.Actor(99, "DOCTOR"), handover, new HandoverReportService.ReportRequest(UUID.randomUUID(), 1, List.of()))).status());
        assertEquals(404, assertThrows(HandoverFailure.class, () -> service.create(actor, other,
                new HandoverReportService.ReportRequest(UUID.randomUUID(), 1, List.of()))).status());
        jdbc.update("UPDATE handover_revisions SET frozen_at = NULL WHERE handover_id = ? AND revision = 1", handover);
        assertEquals(422, assertThrows(HandoverFailure.class, () -> service.create(actor, handover,
                new HandoverReportService.ReportRequest(UUID.randomUUID(), 1, List.of()))).status());
    }

    @Test
    void draftPrintIsExplicitlyUnconfirmedAndNeverPersistsAConfirmedReport() throws Exception {
        UUID pending = UUID.randomUUID();
        Timestamp timestamp = Timestamp.from(NOW);
        jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, incoming_doctor_id, "
                        + "revision, version, status, created_at) VALUES (?, ?, ?, 1, 2, 1, 3, 'AWAITING_ACCEPTANCE', ?)",
                pending, department, LocalDate.of(2026, 11, 28), timestamp);
        jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues, frozen_at) "
                + "VALUES (?, 1, 'Synthetic draft summary', TRUE, ?)", pending, timestamp);
        jdbc.update("INSERT INTO handover_confirmations (id, handover_id, revision, side, actor_id, actor_role, "
                        + "replaced_doctor_id, administrative, confirmed_at) VALUES (?, ?, 1, 'OUTGOING', 1, 'DOCTOR', 1, FALSE, ?)",
                UUID.randomUUID(), pending, timestamp);
        var draft = service.draftPrint(actor, pending, 1);
        assertTrue(draft.fileName().endsWith("-DRAFT.pdf"));
        assertEquals(1, events.stream().filter(event -> "handover.report.draft_print".equals(event.action())).count());
        assertEquals("application/pdf", draft.contentType());
        assertTrue(draft.pdf().length > 100);
        String extracted;
        try (var document = new com.itextpdf.kernel.pdf.PdfDocument(new com.itextpdf.kernel.pdf.PdfReader(
                new java.io.ByteArrayInputStream(draft.pdf())))) {
            extracted = com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor.getTextFromPage(document.getPage(1));
        }
        assertTrue(extracted.contains("ЧЕРНЕТКА"), "Draft print must carry a visible draft label");
        assertTrue(extracted.contains("НЕ ПРИЙНЯТО"));
        assertTrue(extracted.contains("НЕ ПІДТВЕРДЖЕНО"));
        assertTrue(extracted.contains("Очікує прийняття"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_reports WHERE handover_id = ?",
                Integer.class, pending));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_events WHERE handover_id = ? "
                + "AND action = 'REPORT_DRAFT_PRINTED'", Integer.class, pending));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_notifications n JOIN handover_events e "
                + "ON e.id = n.event_id WHERE e.handover_id = ?", Integer.class, pending));
        assertEquals(409, assertThrows(HandoverFailure.class,
                () -> service.draftPrint(actor, handover, 1)).status());
        assertEquals(404, assertThrows(HandoverFailure.class,
                () -> service.draftPrint(new HandoverService.Actor(99, "DOCTOR"), pending, 1)).status());
        assertEquals(400, assertThrows(HandoverFailure.class,
                () -> service.draftPrint(actor, pending, 0)).status());
    }

    @Test
    void longConfirmedReportPaginatesWithoutEmptyPagesOrTruncatedText() throws Exception {
        var created = service.create(actor, handover,
                new HandoverReportService.ReportRequest(UUID.randomUUID(), 1, List.of()));
        byte[] pdf = service.download(actor, handover, created.id()).pdf();
        try (var document = new com.itextpdf.kernel.pdf.PdfDocument(new com.itextpdf.kernel.pdf.PdfReader(
                new java.io.ByteArrayInputStream(pdf)))) {
            int pages = document.getNumberOfPages();
            assertTrue(pages >= 2, "A long confirmed report must paginate");
            StringBuilder text = new StringBuilder();
            for (int page = 1; page <= pages; page++) {
                String pageText = com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor
                        .getTextFromPage(document.getPage(page));
                assertFalse(pageText.isBlank(), "Page " + page + " must not be empty");
                text.append(pageText);
            }
            int occurrences = text.toString().split("Довгий текст", -1).length - 1;
            assertTrue(occurrences >= 50, "Long text must not be truncated; occurrences=" + occurrences);
            assertTrue(text.toString().contains("Стор. 1 з " + pages));
        }
    }

    private UUID acknowledgedAmendment(String content, String status) {
        UUID id = UUID.randomUUID();
        Timestamp timestamp = Timestamp.from(NOW);
        boolean acknowledged = status.equals("ACKNOWLEDGED");
        Timestamp submittedAt = status.equals("DRAFT") ? null : timestamp;
        jdbc.update("INSERT INTO handover_amendments (id, handover_id, original_revision, version, status, author_id, "
                        + "author_role, responsible_doctor_id, reason, content, created_at, submitted_at, acknowledged_by, "
                        + "acknowledged_role, acknowledged_at) VALUES (?, ?, 1, ?, ?, 1, 'DOCTOR', 2, ?, ?, ?, ?, ?, ?, ?)",
                id, handover, acknowledged ? 2 : 0, status, "Synthetic correction", content, timestamp, submittedAt,
                acknowledged ? 2 : null, acknowledged ? "DOCTOR" : null, acknowledged ? timestamp : null);
        return id;
    }
}

