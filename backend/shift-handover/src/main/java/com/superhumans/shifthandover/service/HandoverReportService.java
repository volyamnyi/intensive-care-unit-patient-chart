package com.superhumans.shifthandover.service;

import com.itextpdf.io.font.PdfEncodings;
import com.itextpdf.kernel.colors.DeviceRgb;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.font.PdfFontFactory;
import com.itextpdf.kernel.geom.PageSize;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.element.Cell;
import com.itextpdf.layout.element.Paragraph;
import com.itextpdf.layout.element.Table;
import com.itextpdf.layout.properties.TextAlignment;
import com.itextpdf.layout.properties.UnitValue;
import com.itextpdf.layout.properties.VerticalAlignment;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Concrete-revision immutable PDF artifact; no unconfirmed data and no automatic amendment inclusion. */
public final class HandoverReportService {
    public record ReportRequest(UUID requestKey, int revision, List<UUID> includedAmendments) {}
    public record ReportView(UUID id, UUID handoverId, int revision, int originalRevision, List<UUID> includedAmendments,
            long printedBy, String printedRole, Instant printedAt, String fileName, String contentType,
            long pdfLength, String pdfSha256, String pdfUrl, UUID eventId, UUID requestKey) {}
    public record ReportPage(List<ReportView> items, long total, int page, int size) {}
    public record ReportDownload(byte[] pdf, String fileName, String contentType, String sha256) {}

    private static final String CONTENT_TYPE = "application/pdf";
    private static final List<String> CARD_FIELDS = List.of("state", "changes", "results", "actions", "unresolved",
            "monitoring", "next", "escalation", "attention", "unscheduled", "consultations", "procedures",
            "evacuation", "reconstruction", "tasks");

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    public HandoverReportService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
    }

    public ReportView create(HandoverService.Actor actor, UUID handoverId, ReportRequest request) {
        validate(request);
        return tx.execute(status -> {
            var row = core.row(handoverId, true);
            core.access(actor, row);
            // Explicit ordering is caller-controlled, but only exact, acknowledged parent/revision IDs are accepted.
            List<UUID> amendments = request.includedAmendments().stream().toList();
            String payloadHash = sha256((request.revision() + "\n" + amendments.stream().map(UUID::toString)
                    .reduce("", (left, right) -> left + "\n" + right)).getBytes(StandardCharsets.UTF_8));
            var replay = jdbc.query("SELECT id FROM handover_reports WHERE handover_id = ? AND actor_id = ? AND request_key = ?",
                    (rs, index) -> rs.getObject(1, UUID.class), handoverId, actor.id(), request.requestKey());
            if (!replay.isEmpty()) {
                UUID reportId = replay.getFirst();
                String previousHash = jdbc.queryForObject("SELECT payload_hash FROM handover_reports WHERE id = ?", String.class, reportId);
                if (!payloadHash.equals(previousHash)) {
                    throw failure(409, "IDEMPOTENCY_CONFLICT", "Ключ звіту вже використано з іншими параметрами.");
                }
                return view(handoverId, reportId);
            }

            RevisionSource source = revision(handoverId, request.revision());
            int confirmations = jdbc.queryForObject("SELECT COUNT(*) FROM handover_confirmations "
                    + "WHERE handover_id = ? AND revision = ?", Integer.class, handoverId, request.revision());
            if (source.frozenAt() == null || confirmations != 2) {
                throw failure(422, "HANDOVER_UNCONFIRMED_REVISION", "PDF доступний лише за підтвердженою frozen revision.");
            }
            List<Amendment> selected = new ArrayList<>();
            for (UUID id : amendments) {
                var matches = jdbc.query("SELECT id, original_revision, author_id, author_role, responsible_doctor_id, "
                                + "reason, content, created_at, submitted_at, acknowledged_by, acknowledged_role, acknowledged_at "
                                + "FROM handover_amendments WHERE id = ? AND handover_id = ? AND original_revision = ? "
                                + "AND status = 'ACKNOWLEDGED'", (rs, index) -> new Amendment(rs.getObject(1, UUID.class),
                                rs.getInt(2), rs.getLong(3), rs.getString(4), rs.getLong(5), rs.getString(6), rs.getString(7),
                                instant(rs.getTimestamp(8)), instant(rs.getTimestamp(9)), rs.getLong(10), rs.getString(11),
                                instant(rs.getTimestamp(12))), id, handoverId, request.revision());
                if (matches.size() != 1) {
                    throw failure(422, "HANDOVER_AMENDMENT_NOT_ACKNOWLEDGED",
                            "Доповнення можна явно включити лише після особистого ознайомлення.");
                }
                selected.add(matches.getFirst());
            }

            Instant printedAt = clock.instant();
            UUID reportId = UUID.randomUUID();
            String fileName = "handover-" + handoverId + "-revision-" + request.revision() + ".pdf";
            byte[] pdf = render(actor, row, request.revision(), source, selected, reportId, printedAt, fileName, false);
            String digest = sha256(pdf);
            UUID eventId = core.event(actor, handoverId, request.revision(), "REPORT_GENERATED", null);
            jdbc.update("INSERT INTO handover_reports (id, handover_id, revision, original_revision, actor_id, actor_role, "
                            + "request_key, payload_hash, file_name, content_type, pdf, pdf_length, sha256, created_at, event_id) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    reportId, handoverId, request.revision(), request.revision(), actor.id(), actor.role(), request.requestKey(),
                    payloadHash, fileName, CONTENT_TYPE, pdf, pdf.length, digest, Timestamp.from(printedAt), eventId);
            for (int i = 0; i < amendments.size(); i++) {
                jdbc.update("INSERT INTO handover_report_amendments (report_id, amendment_id, position) VALUES (?, ?, ?)",
                        reportId, amendments.get(i), i);
            }
            return view(handoverId, reportId);
        });
    }

    public ReportPage list(HandoverService.Actor actor, UUID handoverId, int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw failure(400, "VALIDATION_ERROR", "Некоректні параметри сторінки.");
        }
        return tx.execute(status -> {
            core.access(actor, core.row(handoverId, false));
            long total = jdbc.queryForObject("SELECT COUNT(*) FROM handover_reports WHERE handover_id = ?", Long.class, handoverId);
            var items = jdbc.query("SELECT id FROM handover_reports WHERE handover_id = ? "
                            + "ORDER BY created_at DESC, id LIMIT ? OFFSET ?", (rs, index) -> rs.getObject(1, UUID.class),
                    handoverId, size, page * size).stream().map(id -> view(handoverId, id)).toList();
            return new ReportPage(items, total, page, size);
        });
    }

    public ReportView get(HandoverService.Actor actor, UUID handoverId, UUID reportId) {
        return tx.execute(status -> {
            core.access(actor, core.row(handoverId, false));
            return view(handoverId, reportId);
        });
    }

    public ReportDownload download(HandoverService.Actor actor, UUID handoverId, UUID reportId) {
        return tx.execute(status -> {
            core.access(actor, core.row(handoverId, false));
            var rows = jdbc.query("SELECT pdf, file_name, content_type, sha256 FROM handover_reports "
                            + "WHERE id = ? AND handover_id = ?", (rs, index) -> new ReportDownload(rs.getBytes(1),
                            rs.getString(2), rs.getString(3), rs.getString(4)), reportId, handoverId);
            if (rows.isEmpty()) {
                throw failure(404, "NOT_FOUND", "Звіт не знайдено.");
            }
            return rows.getFirst();
        });
    }

    /**
     * Explicit draft print before acceptance. It is not a report artifact, is not persisted,
     * and states the revision status and actual confirmation count instead of inventing confirmation.
     */
    public ReportDownload draftPrint(HandoverService.Actor actor, UUID handoverId, int revision) {
        if (revision < 1) {
            throw failure(400, "VALIDATION_ERROR", "Некоректна редакція.");
        }
        return tx.execute(status -> {
            var row = core.row(handoverId, false);
            core.access(actor, row);
            var source = revision(handoverId, revision);
            Integer confirmations = jdbc.queryForObject("SELECT COUNT(*) FROM handover_confirmations "
                    + "WHERE handover_id = ? AND revision = ?", Integer.class, handoverId, revision);
            if (source.frozenAt() != null && confirmations != null && confirmations >= 2) {
                throw failure(409, "HANDOVER_ALREADY_CONFIRMED",
                        "Редакція вже підтверджена; використайте звіт підтвердженої редакції.");
            }
            Instant printedAt = clock.instant();
            String fileName = "handover-" + handoverId + "-revision-" + revision + "-DRAFT.pdf";
            byte[] pdf = render(actor, row, revision, source, List.of(), UUID.randomUUID(), printedAt, fileName, true);
            core.auditOnly(actor, handoverId, revision, "REPORT_DRAFT_PRINTED");
            return new ReportDownload(pdf, fileName, CONTENT_TYPE, sha256(pdf));
        });
    }

    private ReportView view(UUID handoverId, UUID reportId) {
        var rows = jdbc.query("SELECT id, handover_id, revision, original_revision, actor_id, actor_role, created_at, "
                        + "file_name, content_type, pdf_length, sha256, event_id, request_key FROM handover_reports "
                        + "WHERE id = ? AND handover_id = ?", (rs, index) -> new ReportView(rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class), rs.getInt(3), rs.getInt(4), List.of(), rs.getLong(5), rs.getString(6),
                        rs.getTimestamp(7).toInstant(), rs.getString(8), rs.getString(9), rs.getLong(10), rs.getString(11),
                        "/api/handovers/" + handoverId + "/reports/" + reportId + "/pdf", rs.getObject(12, UUID.class),
                        rs.getObject(13, UUID.class)), reportId, handoverId);
        if (rows.isEmpty()) {
            throw failure(404, "NOT_FOUND", "Звіт не знайдено.");
        }
        ReportView base = rows.getFirst();
        var amendments = jdbc.query("SELECT amendment_id FROM handover_report_amendments WHERE report_id = ? ORDER BY position",
                (rs, index) -> rs.getObject(1, UUID.class), reportId);
        String url = base.pdfUrl();
        return new ReportView(base.id(), base.handoverId(), base.revision(), base.originalRevision(), List.copyOf(amendments),
                base.printedBy(), base.printedRole(), base.printedAt(), base.fileName(), base.contentType(), base.pdfLength(),
                base.pdfSha256(), url, base.eventId(), base.requestKey());
    }

    private RevisionSource revision(UUID handoverId, int revision) {
        var rows = jdbc.query("SELECT summary, no_issues, frozen_at, source_attestation_id FROM handover_revisions "
                        + "WHERE handover_id = ? AND revision = ?", (rs, index) -> new RevisionSource(rs.getString(1),
                        rs.getBoolean(2), instant(rs.getTimestamp(3)), rs.getObject(4, UUID.class)), handoverId, revision);
        if (rows.isEmpty()) {
            throw failure(404, "NOT_FOUND", "Редакцію не знайдено.");
        }
        return rows.getFirst();
    }

    private byte[] render(HandoverService.Actor actor, HandoverService.Row row, int reportRevision, RevisionSource source,
            List<Amendment> amendments, UUID reportId, Instant printedAt, String fileName, boolean draft) {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PdfFont font = PdfFontFactory.createFont(fontBytes(), PdfEncodings.IDENTITY_H,
                    PdfFontFactory.EmbeddingStrategy.FORCE_EMBEDDED);
            try (PdfDocument pdf = new PdfDocument(new PdfWriter(output)); Document document = new Document(pdf, PageSize.A4, false)) {
                pdf.getDocumentInfo().setTitle(draft
                        ? "Supercare Shift Handover — DRAFT, not accepted"
                        : "Supercare Shift Handover — confirmed revision");
                pdf.getDocumentInfo().setAuthor("Supercare Shift Handover");
                pdf.getDocumentInfo().setSubject(draft
                        ? "Draft print; not a confirmed report; no confirmation is invented"
                        : "Immutable clinical handover report; manual source; no unconfirmed data");
                document.setFont(font).setFontSize(9).setMargins(36, 36, 36, 36);
                if (draft) {
                    int present = jdbc.queryForObject("SELECT COUNT(*) FROM handover_confirmations "
                            + "WHERE handover_id = ? AND revision = ?", Integer.class, row.id(), reportRevision);
                    document.add(new Paragraph("ЧЕРНЕТКА — НЕ ПРИЙНЯТО · DRAFT — NOT ACCEPTED")
                            .setBold().setFontSize(16).setFontColor(new DeviceRgb(0.65f, 0.05f, 0.05f)));
                    document.add(new Paragraph("Це чернетковий друк. Він НЕ є підтвердженим звітом і не засвідчує прийняття. "
                            + "Фактичних особистих підтверджень: " + present + " з 2. Статус передачі: "
                            + statusLabel(row.status()) + ".").setBold());
                } else {
                    document.add(new Paragraph("SUPERCARE — ПЕРЕДАЧА ЗМІНИ").setBold().setFontSize(16));
                    document.add(new Paragraph("Незмінний звіт за підтвердженою редакцією. Непідтверджені чернетки не включаються."));
                }
                document.add(new Paragraph((draft ? "Draft print ID (not a report): " : "Report ID: ") + reportId
                        + "\nFile: " + fileName + "\nPrinted at: " + printedAt
                        + "\nPrinted by actual user ID: " + actor.id() + "; role: " + actor.role()));
                document.add(new Paragraph("Handover ID: " + row.id() + "\nDepartment ID: " + row.department()
                        + "\nIncoming shift date: " + row.date() + "\nRevision: " + reportRevision + "\nVersion at printing: "
                        + row.version() + "\nСтатус передачі: " + statusLabel(row.status())
                        + "\nAssignment epoch: " + row.assignmentEpoch()));
                document.add(new Paragraph("Outgoing doctor ID: " + row.outgoing() + "\nOriginal incoming doctor ID: "
                        + row.originalIncoming() + "\nCurrent incoming doctor ID: " + row.incoming() + "\nOriginal scheduled "
                        + "recipient is not rewritten by no-show/temporary assignment.").setKeepTogether(false));

                document.add(new Paragraph("1. ПІДСУМОК ЗМІНИ").setBold().setFontSize(13));
                document.add(new Paragraph(text(source.summary())).setKeepTogether(false));
                document.add(new Paragraph("Explicit no issues: " + source.noIssues()));
                document.add(new Paragraph("Frozen at: " + source.frozenAt() + "\nRevision source attestation ID: "
                        + source.sourceAttestationId()));
                sourceAttestation(document, row.id(), reportRevision, source.sourceAttestationId());
                document.add(new Paragraph("Manual source status: MANUAL_FALLBACK. Automatic complete source coverage and live "
                        + "freshness are UNAVAILABLE unless explicitly verified. No numeric statistic is invented; missing values "
                        + "are not shown as zero. Original memo is a separate read-only resource and is not rewritten by this report."));

                document.add(new Paragraph(draft ? "2. КОНТРОЛЬНЕ ОЗНАЙОМЛЕННЯ — ЧЕРНЕТКА, НЕ ПІДТВЕРДЖЕНО"
                        : "2. КОНТРОЛЬНЕ ОЗНАЙОМЛЕННЯ").setBold().setFontSize(13));
                confirmations(document, row.id(), reportRevision);
                document.add(new Paragraph("Administrative confirmations, where present, retain actual administrator identity/role, "
                        + "replaced doctor, reason and are distinguished from personal doctor confirmations."));

                document.add(new Paragraph("3. КАРТКИ ПАЦІЄНТІВ / ПОВНІ КЛІНІЧНІ ТЕКСТИ").setBold().setFontSize(13));
                patients(document, row.id(), reportRevision);

                document.add(new Paragraph("4. НЕПРИБУТТЯ ТА ОПЕРАЦІЙНІ ВИНЯТКИ").setBold().setFontSize(13));
                operationalHistory(document, row.id(), reportRevision);

                document.add(new Paragraph("5. ЯВНО ВКЛЮЧЕНІ ПІДТВЕРДЖЕНІ ДОПОВНЕННЯ").setBold().setFontSize(13));
                if (amendments.isEmpty()) {
                    document.add(new Paragraph("No amendments explicitly included. Unconfirmed/not-selected amendments are excluded."));
                }
                for (Amendment amendment : amendments) {
                    document.add(new Paragraph("Amendment ID: " + amendment.id() + "\nOriginal revision: " + amendment.originalRevision()
                            + "\nAuthor actual user ID: " + amendment.authorId() + "; role: " + amendment.authorRole()
                            + "\nResponsible doctor ID: " + amendment.responsibleDoctorId() + "\nReason: " + text(amendment.reason())
                            + "\nCreated: " + amendment.createdAt() + "\nSubmitted: " + amendment.submittedAt()
                            + "\nAcknowledged by actual user ID: " + amendment.acknowledgedBy() + "; role: "
                            + text(amendment.acknowledgedRole()) + "\nAcknowledged at: " + amendment.acknowledgedAt()));
                    document.add(new Paragraph("Content:\n" + text(amendment.content())).setKeepTogether(false));
                }

                document.add(new Paragraph("6. ІСТОРІЯ ПОДІЙ РЕДАКЦІЇ").setBold().setFontSize(13));
                history(document, row.id(), reportRevision);
                document.add(new Paragraph(draft
                        ? "Print history: this draft print is recorded as REPORT_DRAFT_PRINTED and is not a report artifact. "
                                + "It does not create or imply any confirmation. No unconfirmed task, source or memo content is "
                                + "synthesized. No external MIS write or network fetch is performed by PDF generation."
                        : "Print history: this immutable generated artifact itself is recorded as REPORT_GENERATED. "
                                + "No update/delete API exists. No unconfirmed task, source or memo content is synthesized. "
                                + "No external MIS write or network fetch is performed by PDF generation.").setKeepTogether(false));

                document.add(new Paragraph("7. ЗАВДАННЯ НА НАСТУПНУ ЗМІНУ (ЗАФІКСОВАНИЙ СТАН НА МОМЕНТ ЗДАЧІ)")
                        .setBold().setFontSize(13));
                tasks(document, row.id(), reportRevision);

                document.add(new Paragraph("8. ПОХОДЖЕННЯ, ЗМІНИ ДЖЕРЕЛА ТА ФАКТИЧНА ПОВНОТА").setBold().setFontSize(13));
                provenance(document, row.id(), reportRevision, amendments.size());

                int pages = pdf.getNumberOfPages();
                if (draft) {
                    for (int page = 1; page <= pages; page++) {
                        document.showTextAligned(new Paragraph("ЧЕРНЕТКА · НЕ ПРИЙНЯТО")
                                        .setFontColor(new DeviceRgb(0.86f, 0.62f, 0.62f)).setFontSize(44),
                                297, 421, page, TextAlignment.CENTER, VerticalAlignment.MIDDLE, 45);
                    }
                }
                for (int page = 1; page <= pages; page++) {
                    document.showTextAligned(new Paragraph((draft ? "ЧЕРНЕТКА · НЕ ПІДТВЕРДЖЕНО · " : "")
                                    + "Стор. " + page + " з " + pages + " · Report ID: " + reportId),
                            297, 20, page, TextAlignment.CENTER, VerticalAlignment.BOTTOM, 0);
                }
            }
            return output.toByteArray();
        } catch (IOException error) {
            throw new IllegalStateException("Unable to create handover PDF", error);
        }
    }

     private void sourceAttestation(Document document, UUID id, int revision, UUID attestationId) {
        var rows = jdbc.query("SELECT actor_id, reason, provenance, attested_at, content_version FROM handover_source_attestations "
                        + "WHERE id = ? AND handover_id = ? AND revision = ?", (rs, index) -> new String[] {
                        Long.toString(rs.getLong(1)), rs.getString(2), rs.getString(3), String.valueOf(rs.getTimestamp(4)),
                        Integer.toString(rs.getInt(5))}, attestationId, id, revision);
        if (rows.isEmpty()) {
            document.add(new Paragraph("Manual source attestation unavailable. Confirmation should not have been issued."));
        } else {
            String[] value = rows.getFirst();
            document.add(new Paragraph("Manual attestation by actual user ID: " + value[0] + "\nReason: " + text(value[1])
                    + "\nProvenance / whole-source review: " + text(value[2]) + "\nAttested at: " + value[3]
                    + "\nContent version: " + value[4] + "\nSource type: MANUAL_FALLBACK; automatic source status: UNAVAILABLE"));
        }
    }

    private void confirmations(Document document, UUID id, int revision) {
        var rows = jdbc.query("SELECT side, actor_id, actor_role, replaced_doctor_id, administrative, reason, confirmed_at "
                        + "FROM handover_confirmations WHERE handover_id = ? AND revision = ? ORDER BY side, confirmed_at, id",
                (rs, index) -> new Confirmation(rs.getString(1), rs.getLong(2), rs.getString(3), rs.getLong(4),
                        rs.getBoolean(5), rs.getString(6), rs.getTimestamp(7).toInstant()), id, revision);
        for (Confirmation value : rows) {
            document.add(new Paragraph(value.side() + ": actual user ID " + value.actorId() + "; role " + value.actorRole()
                    + "; replaced doctor ID " + value.replacedDoctorId() + "; administrative=" + value.administrative()
                    + "; confirmed at " + value.confirmedAt() + "\nReason: " + text(value.reason())).setKeepTogether(false));
        }
    }

    private void patients(Document document, UUID id, int revision) {
        var cards = jdbc.query("SELECT id, episode_id, patient_id, hospitalization_id, episode_version, episode_status, "
                        + "ward, bed, inclusion_reason, content FROM handover_patient_snapshots WHERE handover_id = ? "
                        + "AND revision = ? ORDER BY patient_id, episode_id", (rs, index) -> new PatientCard(rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class), rs.getLong(3), rs.getObject(4, UUID.class), rs.getInt(5), rs.getString(6),
                        rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10)), id, revision);
        if (cards.isEmpty()) {
            document.add(new Paragraph("No patient cards. Source says explicit no issues; this is not a numeric zero-statistic claim."));
        }
        for (PatientCard card : cards) {
            document.add(new Paragraph("PATIENT CARD " + card.id() + "\nEpisode ID: " + card.episodeId() + "\nPatient ID: "
                    + card.patientId() + "\nHospitalization ID: " + card.hospitalizationId() + "\nEpisode version: "
                    + card.episodeVersion() + "\nEpisode status: " + text(card.episodeStatus()) + "\nWard: " + text(card.ward())
                    + "\nBed: " + text(card.bed()) + "\nInclusion reason: " + text(card.inclusionReason())).setKeepTogether(false));
            Table table = new Table(UnitValue.createPercentArray(new float[] {30, 70})).useAllAvailableWidth();
             table.setKeepTogether(false);
            table.addCell(cell("FIELD"));
            table.addCell(cell("FULL TEXT — NOT TRUNCATED"));
            var fields = HandoverClinicalContent.decode(card.content());
            for (String key : CARD_FIELDS) {
                table.addCell(cell(key));
                table.addCell(cell("NOT_APPLICABLE".equals(fields.get(key + "Applicability"))
                        ? "Not applicable (explicit decision)" : text(fields.get(key))));
            }
            if ("APPLICABLE".equals(fields.get("evacuationApplicability"))) {
                for (String key : List.of("evacuationPlanStatus", "evacuationDate", "evacuationEtaStatus",
                        "evacuationEta", "evacuationPreparation", "evacuationEscort",
                        "evacuationUnresolved", "evacuationResponsible")) {
                    table.addCell(cell(key));
                    table.addCell(cell(text(fields.get(key))));
                }
            }
            if ("APPLICABLE".equals(fields.get("reconstructionApplicability"))) {
                for (String key : List.of("reconstructionFlap", "reconstructionLocation", "reconstructionBorders",
                        "reconstructionMonitoringMethod", "reconstructionMonitoringSigns", "reconstructionLastResult",
                        "reconstructionLastResultAt", "reconstructionShiftChanges", "reconstructionFrequency",
                        "reconstructionOrders", "reconstructionJointReviewStatus", "reconstructionJointReviewAt",
                        "reconstructionJointReviewParticipants", "reconstructionJointReviewResult",
                        "reconstructionJointReviewReason")) {
                    table.addCell(cell(key));
                    table.addCell(cell(text(fields.get(key))));
                }
            }
            document.add(table);
        }
    }

    private void operationalHistory(Document document, UUID id, int revision) {
        var noShows = jdbc.query("SELECT n.id, n.assignment_epoch, n.expected_doctor_id, e.actor_id, e.actor_role, "
                        + "e.reason, e.occurred_at FROM handover_no_show_events n JOIN handover_events e ON e.id = n.id "
                        + "WHERE n.handover_id = ? AND n.revision = ? ORDER BY n.assignment_epoch, n.id", (rs, index) ->
                        "NO_SHOW " + rs.getObject(1, UUID.class) + "; epoch=" + rs.getInt(2) + "; expectedDoctor="
                        + rs.getLong(3) + "; actualActor=" + rs.getLong(4) + "; role=" + rs.getString(5)
                        + "; reason=" + text(rs.getString(6)) + "; at=" + rs.getTimestamp(7), id, revision);
        var assignments = jdbc.query("SELECT a.id, a.assignment_epoch, a.previous_doctor_id, a.doctor_id, "
                        + "a.resolves_no_show_id, e.actor_id, e.actor_role, e.reason, e.occurred_at FROM handover_recipient_assignments a "
                        + "JOIN handover_events e ON e.id = a.id WHERE a.handover_id = ? AND a.revision = ? ORDER BY a.assignment_epoch",
                (rs, index) -> "RECIPIENT_ASSIGN " + rs.getObject(1, UUID.class) + "; epoch=" + rs.getInt(2)
                        + "; previousDoctor=" + rs.getLong(3) + "; doctor=" + rs.getLong(4) + "; resolvesNoShow="
                        + rs.getObject(5, UUID.class) + "; actualActor=" + rs.getLong(6) + "; role=" + rs.getString(7)
                        + "; reason=" + text(rs.getString(8)) + "; at=" + rs.getTimestamp(9), id, revision);
        if (noShows.isEmpty() && assignments.isEmpty()) {
            document.add(new Paragraph("No no-show/temporary recipient exception recorded on this revision."));
        }
        noShows.forEach(value -> document.add(new Paragraph(value).setKeepTogether(false)));
        assignments.forEach(value -> document.add(new Paragraph(value).setKeepTogether(false)));
    }

    private void history(Document document, UUID id, int revision) {
        var events = jdbc.query("SELECT id, action, actor_id, actor_role, reason, occurred_at FROM handover_events "
                        + "WHERE handover_id = ? AND revision = ? ORDER BY occurred_at, id", (rs, index) ->
                        rs.getObject(1, UUID.class) + "; " + rs.getString(2) + "; actualActor=" + rs.getLong(3) + "; role="
                                + rs.getString(4) + "; reason=" + text(rs.getString(5)) + "; at=" + rs.getTimestamp(6),
                id, revision);
        if (events.isEmpty()) {
            document.add(new Paragraph("No additional event history; confirmations above remain authoritative."));
        }
        events.forEach(value -> document.add(new Paragraph(value).setKeepTogether(false)));
    }

     private void tasks(Document document, UUID id, int revision) {
        var rows = jdbc.query("SELECT task_id, patient_id, episode_id, source, action, due_at, due_condition, responsible, "
                        + "status, reason, task_version FROM handover_task_snapshots WHERE handover_id = ? AND revision = ? "
                        + "ORDER BY due_at NULLS LAST, task_id",
                (rs, index) -> new TaskSnapshotRow(rs.getObject(1, UUID.class), rs.getObject(2, Long.class),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5), rs.getTimestamp(6) == null ? null
                                : rs.getTimestamp(6).toInstant(), rs.getString(7), rs.getString(8), rs.getString(9),
                        rs.getString(10), rs.getLong(11)), id, revision);
        if (rows.isEmpty()) {
            document.add(new Paragraph("Жодного завдання не було зафіксовано в цій редакції. Це не означає, що клінічних "
                    + "завдань не існує: автоматичне джерело завдань UNAVAILABLE."));
            return;
        }
        for (TaskSnapshotRow task : rows) {
            document.add(new Paragraph("Task ID: " + task.taskId() + "\nPatient ID: " + value(task.patientId())
                    + "\nEpisode ID: " + value(task.episodeId()) + "\nSource: " + text(task.source())
                    + "\nAction: " + text(task.action()) + "\nDue at: " + value(task.dueAt())
                    + "\nDue condition: " + text(task.dueCondition()) + "\nResponsible: " + text(task.responsible())
                    + "\nStatus at submit: " + text(task.status()) + "\nReason: " + text(task.reason())
                    + "\nTask version: " + task.taskVersion()
                    + "\nNote: submit freezes this snapshot; later live task changes never rewrite it and never "
                    + "auto-complete a clinical task.").setKeepTogether(false));
        }
    }

    private void provenance(Document document, UUID id, int revision, int includedAmendments) {
        int cards = jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ? AND revision = ?",
                Integer.class, id, revision);
        int tasks = jdbc.queryForObject("SELECT COUNT(*) FROM handover_task_snapshots WHERE handover_id = ? AND revision = ?",
                Integer.class, id, revision);
        int events = jdbc.queryForObject("SELECT COUNT(*) FROM handover_events WHERE handover_id = ? AND revision = ?",
                Integer.class, id, revision);
        int confirmations = jdbc.queryForObject("SELECT COUNT(*) FROM handover_confirmations WHERE handover_id = ? AND revision = ?",
                Integer.class, id, revision);
        document.add(new Paragraph("Factual counts derived only from this frozen revision: patient cards=" + cards
                + "; frozen task snapshots=" + tasks + "; revision events=" + events + "; confirmations=" + confirmations
                + "; explicitly included amendments=" + includedAmendments
                + ".\nNo other numeric statistic (coverage, timeliness, completeness percentage) is computed: the required "
                + "source population is UNAVAILABLE, so percentages would be invented. Absent values are printed as UNAVAILABLE, "
                + "never as zero."));

        var changes = jdbc.query("SELECT id, source_event_id, episode_id, change_type, status, created_at, resolved_at, "
                        + "resolved_by, reason FROM handover_source_changes WHERE handover_id = ? AND revision = ? "
                        + "ORDER BY created_at, id", (rs, index) -> "Source change " + rs.getObject(1, UUID.class)
                        + "; sourceEvent=" + rs.getObject(2, UUID.class) + "; episode=" + value(rs.getObject(3, UUID.class))
                        + "; type=" + rs.getString(4) + "; status=" + rs.getString(5) + "; recordedAt=" + rs.getTimestamp(6)
                        + "; resolvedAt=" + value(rs.getTimestamp(7)) + "; resolvedByActualUser=" + value(rs.getObject(8, Long.class))
                        + "; reason=" + text(rs.getString(9)), id, revision);
        if (changes.isEmpty()) {
            document.add(new Paragraph("No known material source change was recorded against this revision before freezing. "
                    + "This is not proof that the external source never changed: continuous source monitoring is UNAVAILABLE."));
        } else {
            changes.forEach(value -> document.add(new Paragraph(value).setKeepTogether(false)));
        }
        document.add(new Paragraph("Provenance: MANUAL_FALLBACK with explicit doctor attestation. Automatic PPR/source ingestion, "
                + "live watermarks and delivery confirmation are NOT_CERTIFIED in this environment. Original memo, audit events and "
                + "this report remain separate append-only resources.").setKeepTogether(false));
    }

    private static String value(Object value) {
        return value == null ? "UNAVAILABLE" : value.toString();
    }

    private static Cell cell(String value) {
        return new Cell().add(new Paragraph(text(value))).setKeepTogether(false).setPadding(3);
    }

    private static byte[] fontBytes() throws IOException {
        try (InputStream input = HandoverReportService.class.getResourceAsStream("/fonts/DejaVuSans.ttf")) {
            if (input == null) {
                throw new IOException("DejaVuSans font unavailable");
            }
            return input.readAllBytes();
        }
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? "UNAVAILABLE" : value;
    }

    /** Presentation-only localization; stored wire codes never change. */
    private static String statusLabel(String status) {
        return switch (status == null ? "" : status) {
            case "DRAFT" -> "Чернетка";
            case "READY_TO_SUBMIT" -> "Готова до здачі";
            case "AWAITING_ACCEPTANCE" -> "Очікує прийняття";
            case "RETURNED" -> "Повернута";
            case "COMPLETED" -> "Прийнята";
            default -> status == null || status.isBlank() ? "Невідомий статус" : "Невідомий статус (" + status + ")";
        };
    }

    private static void validate(ReportRequest request) {
        if (request == null || request.requestKey() == null || request.revision() < 1 || request.includedAmendments() == null
                || request.includedAmendments().stream().anyMatch(Objects::isNull)
                || request.includedAmendments().size() != request.includedAmendments().stream().distinct().count()) {
            throw failure(400, "VALIDATION_ERROR", "Потрібні requestKey, revision і явний неповторюваний список includedAmendments.");
        }
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static HandoverFailure failure(int status, String code, String message) {
        return new HandoverFailure(status, code, message);
    }

    private record RevisionSource(String summary, boolean noIssues, Instant frozenAt, UUID sourceAttestationId) {}
    private record Confirmation(String side, long actorId, String actorRole, long replacedDoctorId,
            boolean administrative, String reason, Instant confirmedAt) {}
    private record PatientCard(UUID id, UUID episodeId, long patientId, UUID hospitalizationId, int episodeVersion,
            String episodeStatus, String ward, String bed, String inclusionReason, String content) {}
    private record Amendment(UUID id, int originalRevision, long authorId, String authorRole, long responsibleDoctorId,
            String reason, String content, Instant createdAt, Instant submittedAt, long acknowledgedBy,
            String acknowledgedRole, Instant acknowledgedAt) {}
    private record TaskSnapshotRow(UUID taskId, Long patientId, UUID episodeId, String source, String action, Instant dueAt,
            String dueCondition, String responsible, String status, String reason, long taskVersion) {}
}
