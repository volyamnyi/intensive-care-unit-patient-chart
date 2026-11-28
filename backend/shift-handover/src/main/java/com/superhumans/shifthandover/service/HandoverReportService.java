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
import com.superhumans.handovercontract.HandoverEpisodeReader;
import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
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
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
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
    private static final Map<String, String> CARD_LABELS = Map.ofEntries(
            Map.entry("state", "Поточний стан"), Map.entry("changes", "Зміни стану"),
            Map.entry("results", "Результати обстежень"), Map.entry("actions", "Виконані дії"),
            Map.entry("unresolved", "Невирішені питання"), Map.entry("monitoring", "Контроль"),
            Map.entry("next", "Наступні дії"), Map.entry("escalation", "Ескалація"),
            Map.entry("attention", "Особлива увага"), Map.entry("unscheduled", "Позапланові призначення"),
            Map.entry("consultations", "Консультації та обстеження"), Map.entry("procedures", "Процедури та перев’язки"),
            Map.entry("evacuation", "Евакуація"), Map.entry("reconstruction", "Реконструктивні втручання"),
            Map.entry("tasks", "Завдання"));
    private static final Map<String, String> STRUCTURED_LABELS = Map.ofEntries(
            Map.entry("order", "Що призначено"), Map.entry("reason", "Причина"),
            Map.entry("prescribedAt", "Час призначення"), Map.entry("performedAt", "Час виконання"),
            Map.entry("followUp", "Подальший контроль"), Map.entry("owner", "Хто контролює"),
            Map.entry("urgency", "Ургентність"), Map.entry("requestedAt", "Час запиту"),
            Map.entry("result", "Результат"), Map.entry("resultStatus", "Стан результату"),
            Map.entry("nextAction", "Дія наступній зміні"), Map.entry("responsible", "Відповідальний"),
            Map.entry("type", "Тип"), Map.entry("plannedAt", "Запланований час"),
            Map.entry("condition", "Умова"), Map.entry("nextReviewAt", "Наступний огляд"),
            Map.entry("nextReviewCondition", "Умова наступного огляду"),
            Map.entry("unresolved", "Невирішені питання"),
            Map.entry("evacuationPlanStatus", "Стан планування евакуації"),
            Map.entry("evacuationDate", "Дата евакуації"),
            Map.entry("evacuationEtaStatus", "Стан очікуваного часу бригади"),
            Map.entry("evacuationEta", "Очікуваний час бригади"),
            Map.entry("evacuationPreparation", "Підготовка до евакуації"),
            Map.entry("evacuationEscort", "Супровід та забезпечення"),
            Map.entry("evacuationUnresolved", "Невирішені питання евакуації"),
            Map.entry("evacuationResponsible", "Відповідальний за евакуацію"),
            Map.entry("reconstructionFlap", "Опис клаптя"),
            Map.entry("reconstructionLocation", "Локалізація"),
            Map.entry("reconstructionBorders", "Межі"),
            Map.entry("reconstructionMonitoringMethod", "Методика моніторингу"),
            Map.entry("reconstructionMonitoringSigns", "Ознаки моніторингу"),
            Map.entry("reconstructionLastResult", "Останній результат"),
            Map.entry("reconstructionLastResultAt", "Час останнього результату"),
            Map.entry("reconstructionShiftChanges", "Зміни за зміну"),
            Map.entry("reconstructionFrequency", "Фактично призначена частота"),
            Map.entry("reconstructionActualFrequency", "Фактична частота"),
            Map.entry("reconstructionDeviationReason", "Відхилення від нормативу"),
            Map.entry("reconstructionSurgeryAt", "Дата операції"),
            Map.entry("reconstructionPerfusionSuspicion", "Підозра порушення перфузії"),
            Map.entry("reconstructionEscalationRecipient", "Кому повідомлено"),
            Map.entry("reconstructionEscalationAt", "Час повідомлення"),
            Map.entry("reconstructionOrders", "Призначення"),
            Map.entry("reconstructionJointReviewStatus", "Спільний огляд"),
            Map.entry("reconstructionJointReviewAt", "Час огляду"),
            Map.entry("reconstructionJointReviewParticipants", "Учасники огляду"),
            Map.entry("reconstructionJointReviewResult", "Результат огляду"),
            Map.entry("reconstructionJointReviewReason", "Причина відсутності огляду"));
    private static final Map<String, String> VALUE_LABELS = Map.ofEntries(
            Map.entry("URGENT", "Ургентна"), Map.entry("PLANNED", "Планова"),
            Map.entry("PENDING", "Очікується"), Map.entry("RECEIVED", "Отримано"),
            Map.entry("NOT_APPLICABLE", "Не застосовується"), Map.entry("APPLICABLE", "Застосовується"),
            Map.entry("DRESSING", "Перев’язка"), Map.entry("PROCEDURE", "Процедура"),
            Map.entry("WOUND_REVIEW", "Огляд рани"), Map.entry("PERFORMED", "Проведено"),
            Map.entry("NOT_PERFORMED", "Не проведено"), Map.entry("KNOWN", "Відомо"),
            Map.entry("UNKNOWN", "Невідомо"), Map.entry("AGREED", "Погоджено"),
            Map.entry("EVERY_1_HOUR", "Щогодини"), Map.entry("EVERY_2_HOURS", "Кожні 2 години"),
            Map.entry("EVERY_4_HOURS", "Кожні 4 години"), Map.entry("OTHER", "Інша частота"),
            Map.entry("true", "Так"), Map.entry("false", "Ні"));
    private static final java.util.Set<String> LEGACY_METRICS = java.util.Set.of("NEW_HOSPITALIZATIONS",
            "DISCHARGES", "ICU_TRANSFERS", "ACTIVE_INPATIENT_EPISODES");

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Supplier<HandoverEpisodeReader> episodes;
    private final Supplier<HandoverPrescriptionDirectory> prescriptions;

    public HandoverReportService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock) {
        this(core, jdbc, tx, clock, () -> null, () -> null);
    }

    public HandoverReportService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            Supplier<HandoverEpisodeReader> episodes) {
        this(core, jdbc, tx, clock, episodes, () -> null);
    }

    public HandoverReportService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            Supplier<HandoverEpisodeReader> episodes,
            Supplier<HandoverPrescriptionDirectory> prescriptions) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.episodes = episodes;
        this.prescriptions = prescriptions;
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
                throw failure(422, "HANDOVER_UNCONFIRMED_REVISION", "PDF доступний лише за підтвердженою зафіксованою редакцією.");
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
                        ? "Supercare Передача зміни — ЧЕРНЕТКА, не прийнято"
                        : "Supercare Передача зміни — підтверджена редакція");
                pdf.getDocumentInfo().setAuthor("Supercare Передача зміни");
                pdf.getDocumentInfo().setSubject(draft
                        ? "Чернетковий друк; не підтверджений звіт; підтвердження не вигадуються"
                        : "Незмінний клінічний звіт передачі; ручний резерв; без непідтверджених даних");
                document.setFont(font).setFontSize(9).setMargins(36, 36, 36, 36);
                if (draft) {
                    int present = jdbc.queryForObject("SELECT COUNT(*) FROM handover_confirmations "
                            + "WHERE handover_id = ? AND revision = ?", Integer.class, row.id(), reportRevision);
                    document.add(new Paragraph("ЧЕРНЕТКА — НЕ ПРИЙНЯТО")
                            .setBold().setFontSize(16).setFontColor(new DeviceRgb(0.65f, 0.05f, 0.05f)));
                    document.add(new Paragraph("Це чернетковий друк. Він НЕ є підтвердженим звітом і не засвідчує прийняття. "
                            + "Фактичних особистих підтверджень: " + present + " з 2. Статус передачі: "
                            + statusLabel(row.status()) + ".").setBold());
                } else {
                    document.add(new Paragraph("SUPERCARE — ПЕРЕДАЧА ЗМІНИ").setBold().setFontSize(16));
                    document.add(new Paragraph("Незмінний звіт за підтвердженою редакцією. Непідтверджені чернетки не включаються."));
                }
                document.add(new Paragraph((draft ? "Ідентифікатор чернетки (не звіт): " : "Ідентифікатор звіту: ") + reportId
                        + "\nФайл: " + fileName + "\nНадруковано: " + printedAt
                        + "\nНадрукував користувач № " + actor.id() + "; роль: " + actor.role()));
                document.add(new Paragraph("Передача № " + row.id() + "\nВідділення № " + row.department()
                        + "\nДата вхідної зміни: " + row.date() + "\nРедакція: " + reportRevision + "\nВерсія на момент друку: "
                        + row.version() + "\nСтатус передачі: " + statusLabel(row.status())
                        + "\nЦикл призначення: " + row.assignmentEpoch()));
                document.add(new Paragraph("Здаючий лікар № " + row.outgoing() + "\nПочатковий приймач № "
                        + row.originalIncoming() + "\nПоточний приймач № " + row.incoming() + "\nПочатковий призначений приймач не переписується неприбуттям або тимчасовим перепризначенням.").setKeepTogether(false));

                document.add(new Paragraph("1. ПІДСУМОК ЗМІНИ").setBold().setFontSize(13));
                huddle(document, row.id());
                document.add(new Paragraph(text(source.summary())).setKeepTogether(false));
                document.add(new Paragraph("Явно «без питань»: " + source.noIssues()));
                document.add(new Paragraph("Зафіксовано: " + source.frozenAt() + "\nАтестація джерела редакції № "
                        + source.sourceAttestationId()));
                sourceAttestation(document, row.id(), reportRevision, source.sourceAttestationId());
                document.add(new Paragraph("Стан ручного джерела: ручний резерв. Автоматичне повне покриття та свіжість недоступні без явної перевірки. "
                        + "Числові показники не вигадуються; відсутні значення не показуються як нуль. Оригінальна пам’ятка — "
                        + "окремий ресурс лише для читання і не переписується цим звітом."));

                document.add(new Paragraph(draft ? "2. КОНТРОЛЬНЕ ОЗНАЙОМЛЕННЯ — ЧЕРНЕТКА, НЕ ПІДТВЕРДЖЕНО"
                        : "2. КОНТРОЛЬНЕ ОЗНАЙОМЛЕННЯ").setBold().setFontSize(13));
                confirmations(document, row.id(), reportRevision);
                document.add(new Paragraph("Адміністративні підтвердження, якщо є, зберігають фактичного адміністратора, роль, заміщеного лікаря та причину "
                        + "і відрізняються від особистих підтверджень лікаря."));

                document.add(new Paragraph("3. КАРТКИ ПАЦІЄНТІВ / ПОВНІ КЛІНІЧНІ ТЕКСТИ").setBold().setFontSize(13));
                patients(document, row.id(), reportRevision);
                structuredSections(document, row.id(), reportRevision);

                document.add(new Paragraph("4. НЕПРИБУТТЯ ТА ОПЕРАЦІЙНІ ВИНЯТКИ").setBold().setFontSize(13));
                operationalHistory(document, row.id(), reportRevision);

                document.add(new Paragraph("5. ЯВНО ВКЛЮЧЕНІ ПІДТВЕРДЖЕНІ ДОПОВНЕННЯ").setBold().setFontSize(13));
                if (amendments.isEmpty()) {
                    document.add(new Paragraph("Жодного підтвердженого доповнення явно не включено. Непідтверджені або невибрані доповнення не додаються."));
                }
                for (Amendment amendment : amendments) {
                    document.add(new Paragraph("Доповнення № " + amendment.id() + "\nВихідна редакція: " + amendment.originalRevision()
                            + "\nАвтор, користувач № " + amendment.authorId() + "; роль: " + amendment.authorRole()
                            + "\nВідповідальний лікар № " + amendment.responsibleDoctorId() + "\nПричина: " + text(amendment.reason())
                            + "\nСтворено: " + amendment.createdAt() + "\nПодано: " + amendment.submittedAt()
                            + "\nОзнайомився користувач № " + amendment.acknowledgedBy() + "; роль: "
                            + text(amendment.acknowledgedRole()) + "\nОзнайомлення: " + amendment.acknowledgedAt()));
                    document.add(new Paragraph("Зміст:\n" + text(amendment.content())).setKeepTogether(false));
                }

                document.add(new Paragraph("6. ІСТОРІЯ ПОДІЙ РЕДАКЦІЇ").setBold().setFontSize(13));
                history(document, row.id(), reportRevision);
                document.add(new Paragraph(draft
                        ? "Історія друку: цей друк чернетки записується як REPORT_DRAFT_PRINTED і не є артефактом звіту. "
                                + "Він не створює і не означає підтвердження. Непідтверджені завдання, джерела чи текст пам’ятки "
                                + "не синтезуються. PDF не виконує зовнішнього запису в МІС або мережевого запиту."
                        : "Історія друку: цей незмінний артефакт записується як REPORT_GENERATED. "
                                + "API оновлення/видалення не існує. Непідтверджені завдання, джерела чи текст пам’ятки "
                                + "не синтезуються. PDF не виконує зовнішнього запису в МІС або мережевого запиту.").setKeepTogether(false));

                document.add(new Paragraph("7. ЗАВДАННЯ НА НАСТУПНУ ЗМІНУ (ЗАФІКСОВАНИЙ СТАН НА МОМЕНТ ЗДАЧІ)")
                        .setBold().setFontSize(13));
                tasks(document, row.id(), reportRevision);

                document.add(new Paragraph("8. ПОХОДЖЕННЯ, ЗМІНИ ДЖЕРЕЛА ТА ФАКТИЧНА ПОВНОТА").setBold().setFontSize(13));
                provenance(document, row.id(), reportRevision, amendments.size());
                acceptanceBrief(document, row.id(), reportRevision);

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
                                    + "Стор. " + page + " з " + pages + " · Звіт № " + reportId),
                            297, 20, page, TextAlignment.CENTER, VerticalAlignment.BOTTOM, 0);
                }
            }
            return output.toByteArray();
        } catch (IOException error) {
            throw new IllegalStateException("Unable to create handover PDF", error);
        }
    }

     private void huddle(Document document, UUID id) {
        document.add(new Paragraph("1.1 ЩОДЕННА 5-ХВИЛИННА НАРАДА").setBold().setFontSize(13));
        document.add(new Paragraph("Показники наради з явним джерелом і часом; невідоме не друкується як нуль."));
        Long ppr = jdbc.queryForObject("SELECT COUNT(*) FROM handover_ppr_flags WHERE department_id = "
                + "(SELECT department_id FROM handovers WHERE id = ?) AND active = TRUE", Long.class, id);
        metric(document, id, "PPR_ACTIVE_EPISODES", "Пацієнти ППР", "епізодів", ppr,
                "Локальний реєстр ППР", null, null);
        metric(document, id, "NEW_HOSPITALIZATIONS", "Нові госпіталізації", "подій", null, null, null, null);
        metric(document, id, "DISCHARGES", "Виписки", "подій", null, null, null, null);
        metric(document, id, "ICU_TRANSFERS", "Переведення у ВАІТ", "подій", null, null, null, null);
        metric(document, id, "ACTIVE_INPATIENT_EPISODES", "Загальна кількість пацієнтів", "епізодів", null, null, null, null);
        metric(document, id, "ICU_PATIENTS", "Пацієнти в ПІТ", "пацієнтів", null, null, null, null);
        metric(document, id, "TEMPERATURE_OUT_OF_RANGE", "Температура поза межами", "пацієнтів", null, null, null, null);
        metric(document, id, "BP_OUT_OF_RANGE", "Артеріальний тиск поза межами", "пацієнтів", null, null, null, null);
        metric(document, id, "PAIN_OUT_OF_RANGE", "Біль поза межами", "пацієнтів", null, null, null, null);
        metric(document, id, "OTHER_ATTENTION", "Інші ситуації уваги", "пацієнтів", null, null, null, null);
    }

    private void metric(Document document, UUID id, String code, String label, String unit, Long measured,
            String measuredSource, String provenance, Long author) {
        if (measured != null) {
            document.add(new Paragraph(label + ": " + measured + " " + unit
                    + " · джерело: " + measuredSource + (author == null ? "" : " · автор № " + author)));
            return;
        }
        String table = LEGACY_METRICS.contains(code) ? "handover_statistic_attestations" : "handover_huddle_attestations";
        String order = LEGACY_METRICS.contains(code) ? "recorded_at DESC, attestation_seq DESC" : "recorded_at DESC, id DESC";
        var rows = jdbc.query("SELECT metric_value, attested_for, provenance, author_id FROM " + table
                        + " WHERE handover_id = ? AND metric_code = ? ORDER BY " + order + " LIMIT 1",
                (rs, index) -> new Object[] {rs.getLong(1), rs.getTimestamp(2).toInstant(), rs.getString(3), rs.getLong(4)},
                id, code);
        if (rows.isEmpty()) {
            document.add(new Paragraph(label + ": Недоступно · автоматичне джерело не підключене"));
        } else {
            Object[] row = rows.getFirst();
            document.add(new Paragraph(label + ": " + row[0] + " " + unit + " · ручне засвідчення"
                    + " · станом на " + row[1] + " · автор № " + row[3]
                    + " · походження: " + text((String) row[2])));
        }
    }

    private void structuredSections(Document document, UUID id, int revision) {
        document.add(new Paragraph("3.1 СТРУКТУРОВАНІ РОЗДІЛИ 2.2–2.4").setBold().setFontSize(13));
        var cards = jdbc.query("SELECT patient_id, episode_id, prescription_list_id, content FROM handover_patient_snapshots "
                        + "WHERE handover_id = ? AND revision = ? ORDER BY patient_id, episode_id",
                (rs, index) -> new Object[] {rs.getLong(1), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getString(4)}, id, revision);
        boolean any = false;
        for (Object[] card : cards) {
            long patientId = (Long) card[0];
            UUID episodeId = (UUID) card[1];
            UUID listId = (UUID) card[2];
            var content = HandoverClinicalContent.decode((String) card[3]);
            any |= structured(document, patientId, episodeId, listId, "2.2 Позапланові призначення", content.get("unscheduledOrders"),
                    "order", "reason", "prescribedAt", "performedAt", "followUp", "owner");
            any |= structured(document, patientId, episodeId, listId, "2.3 Консультації та обстеження", content.get("consultationRecords"),
                    "urgency", "requestedAt", "performedAt", "result", "resultStatus", "nextAction", "responsible");
            any |= structured(document, patientId, episodeId, listId, "2.4 Процедури та перев’язки", content.get("procedureRecords"),
                    "type", "performedAt", "result", "nextReviewAt", "nextReviewCondition", "responsible", "unresolved");
        }
        if (!any) {
            document.add(new Paragraph("Структуровані розділи 2.2–2.4 не заповнені або явно не застосовні."));
        }
    }

    private boolean structured(Document document, long patientId, UUID episodeId, UUID listId, String title,
            String json, String... fields) {
        var rows = HandoverClinicalContent.decodeList(json);
        if (rows.isEmpty()) {
            return false;
        }
        document.add(new Paragraph(title + " · " + patientLabel(episodeId, listId, patientId)).setBold());
        for (var row : rows) {
            var line = new StringBuilder();
            for (String field : fields) {
                if (!line.isEmpty()) {
                    line.append("; ");
                }
                line.append(STRUCTURED_LABELS.getOrDefault(field, "Поле")).append("=").append(valueLabel(row.get(field) == null ? null : String.valueOf(row.get(field))));
            }
            document.add(new Paragraph(line.toString()).setKeepTogether(false));
        }
        return true;
    }

    private void acceptanceBrief(Document document, UUID id, int revision) {
        document.add(new Paragraph("9. ЩО МАЄ ЗНАТИ ПРИЙМАЮЧИЙ").setBold().setFontSize(13));
        var cards = jdbc.query("SELECT patient_id, episode_id, prescription_list_id, inclusion_reason, content "
                        + "FROM handover_patient_snapshots WHERE handover_id = ? AND revision = ? "
                        + "ORDER BY patient_id, episode_id",
                (rs, index) -> new Object[] {rs.getLong(1), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5)}, id, revision);
        var special = new java.util.ArrayList<String>();
        var unresolved = new java.util.ArrayList<String>();
        var incomplete = new java.util.ArrayList<String>();
        var monitoring = new java.util.ArrayList<String>();
        var evacuations = new java.util.ArrayList<String>();
        for (Object[] card : cards) {
            long patientId = (Long) card[0];
            UUID episodeId = (UUID) card[1];
            UUID listId = (UUID) card[2];
            var content = HandoverClinicalContent.decode((String) card[4]);
            String patient = patientLabel(episodeId, listId, patientId);
            if ("PPR".equalsIgnoreCase((String) card[3])
                    || "APPLICABLE".equals(content.get("attentionApplicability"))) {
                special.add(patient);
            }
            if (!blank(content.get("unresolved"))) {
                unresolved.add(patient + ": " + content.get("unresolved"));
            }
            for (var order : HandoverClinicalContent.decodeList(content.get("unscheduledOrders"))) {
                String performedAt = order.get("performedAt") == null ? null : String.valueOf(order.get("performedAt"));
                String followUp = order.get("followUp") == null ? null : String.valueOf(order.get("followUp"));
                if (blank(performedAt) || !blank(followUp)) {
                    incomplete.add(patient + ": " + (order.get("order") == null ? "" : String.valueOf(order.get("order"))));
                }
            }
            if ("APPLICABLE".equals(content.get("reconstructionApplicability"))
                    || !blank(content.get("monitoring"))) {
                monitoring.add(patient);
            }
            if ("APPLICABLE".equals(content.get("evacuationApplicability"))) {
                evacuations.add(patient + (blank(content.get("evacuationDate")) ? ""
                        : " · " + content.get("evacuationDate")));
            }
        }
        var tasks = jdbc.query("SELECT action FROM handover_tasks WHERE handover_id = ? "
                        + "AND status NOT IN ('COMPLETED','CANCELLED') ORDER BY due_at NULLS LAST, task_id",
                (rs, index) -> rs.getString(1), id);
        list(document, "Пацієнти особливої уваги", special);
        list(document, "Невирішені клінічні питання", unresolved);
        list(document, "Незавершені призначення та контроль", incomplete);
        list(document, "Завдання наступній зміні", tasks);
        list(document, "Пацієнти спеціального моніторингу", monitoring);
        list(document, "Заплановані евакуації", evacuations);
    }

    private static void list(Document document, String title, java.util.List<String> values) {
        document.add(new Paragraph(title + ":").setBold());
        if (values.isEmpty()) {
            document.add(new Paragraph("— немає записів"));
        } else {
            values.forEach(value -> document.add(new Paragraph("• " + value).setKeepTogether(false)));
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private String patientLabel(UUID episodeId, UUID listId, long patientId) {
        HandoverPrescriptionDirectory directory = prescriptions.get();
        if (listId != null && directory != null) {
            try {
                String name = directory.load(listId).map(HandoverPrescriptionDirectory.ListSnapshot::patientName)
                        .orElse(null);
                if (name != null && !name.isBlank()) {
                    return "Пацієнт № " + patientId + " — " + name;
                }
            } catch (RuntimeException unavailable) {
                // Keep the number-only label; never invent a name.
            }
        }
        if (episodeId != null) {
            HandoverEpisodeReader reader = episodes.get();
            if (reader != null) {
                try {
                    String name = reader.find(episodeId).map(HandoverEpisodeReader.Episode::patientName).orElse(null);
                    if (name != null && !name.isBlank()) {
                        return "Пацієнт № " + patientId + " — " + name;
                    }
                } catch (RuntimeException unavailable) {
                    // Keep the number-only label; never invent a name.
                }
            }
        }
        return "Пацієнт № " + patientId;
    }

    private void sourceAttestation(Document document, UUID id, int revision, UUID attestationId) {
        var rows = jdbc.query("SELECT actor_id, reason, provenance, attested_at, content_version FROM handover_source_attestations "
                        + "WHERE id = ? AND handover_id = ? AND revision = ?", (rs, index) -> new String[] {
                        Long.toString(rs.getLong(1)), rs.getString(2), rs.getString(3), String.valueOf(rs.getTimestamp(4)),
                        Integer.toString(rs.getInt(5))}, attestationId, id, revision);
        if (rows.isEmpty()) {
            document.add(new Paragraph("Ручна атестація джерела недоступна. Підтвердження не повинно було видаватися."));
        } else {
            String[] value = rows.getFirst();
            document.add(new Paragraph("Ручна атестація, користувач № " + value[0] + "\nПричина: " + text(value[1])
                    + "\nПоходження / перевірка всього джерела: " + text(value[2]) + "\nЗаатестовано: " + value[3]
                    + "\nВерсія вмісту: " + value[4] + "\nТип джерела: ручний резерв; стан автоматичного джерела: недоступний"));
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
                    + "; confirmed at " + value.confirmedAt() + "\nПричина: " + text(value.reason())).setKeepTogether(false));
        }
    }

    private void patients(Document document, UUID id, int revision) {
        var cards = jdbc.query("SELECT id, episode_id, patient_id, hospitalization_id, episode_version, episode_status, "
                        + "ward, bed, inclusion_reason, content, prescription_list_id, prescription_snapshot "
                        + "FROM handover_patient_snapshots WHERE handover_id = ? "
                        + "AND revision = ? ORDER BY patient_id, episode_id", (rs, index) -> new PatientCard(rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class), rs.getLong(3), rs.getObject(4, UUID.class), rs.getInt(5), rs.getString(6),
                        rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10),
                        rs.getObject(11, UUID.class), rs.getString(12)), id, revision);
        if (cards.isEmpty()) {
            document.add(new Paragraph("Немає карток пацієнтів. Джерело явно підтверджує відсутність питань; це не числове твердження про нуль."));
        }
        for (PatientCard card : cards) {
            document.add(new Paragraph("КАРТКА ПАЦІЄНТА " + card.id() + "\nЕпізод № " + card.episodeId() + "\n"
                    + patientLabel(card.episodeId(), card.prescriptionListId(), card.patientId())
                    + "\nЛисток № " + value(card.prescriptionListId()) + "\nГоспіталізація № " + card.hospitalizationId() + "\nВерсія епізоду: "
                    + card.episodeVersion() + "\nСтатус епізоду: " + text(card.episodeStatus()) + "\nПалата: " + text(card.ward())
                    + "\nЛіжко: " + text(card.bed()) + "\nПричина включення: " + text(card.inclusionReason())).setKeepTogether(false));
            var prescriptionItems = HandoverPrescriptionSnapshot.decode(card.prescriptionSnapshot());
            if (!prescriptionItems.isEmpty()) {
                document.add(new Paragraph("Призначення на момент здачі:").setBold());
                prescriptionItems.forEach(item -> document.add(new Paragraph("• " + text(item.medicineName())
                        + (item.method() == null ? "" : " · " + item.method())
                        + (item.regime() == null ? "" : " · " + item.regime())
                        + (item.status() == null ? "" : " · " + item.status())).setKeepTogether(false)));
            }
            Table table = new Table(UnitValue.createPercentArray(new float[] {30, 70})).useAllAvailableWidth();
             table.setKeepTogether(false);
            table.addCell(cell("ПОЛЕ"));
            table.addCell(cell("ПОВНИЙ ТЕКСТ — БЕЗ ОБРІЗАННЯ"));
            var fields = HandoverClinicalContent.decode(card.content());
            for (String key : CARD_FIELDS) {
                table.addCell(cell(CARD_LABELS.getOrDefault(key, STRUCTURED_LABELS.getOrDefault(key, "Поле"))));
                table.addCell(cell("NOT_APPLICABLE".equals(fields.get(key + "Applicability"))
                        ? "Не застосовується (явне рішення)" : valueLabel(fields.get(key))));
            }
            if ("APPLICABLE".equals(fields.get("evacuationApplicability"))) {
                for (String key : List.of("evacuationPlanStatus", "evacuationDate", "evacuationEtaStatus",
                        "evacuationEta", "evacuationPreparation", "evacuationEscort",
                        "evacuationUnresolved", "evacuationResponsible")) {
                    table.addCell(cell(CARD_LABELS.getOrDefault(key, STRUCTURED_LABELS.getOrDefault(key, "Поле"))));
                    table.addCell(cell(valueLabel(fields.get(key))));
                }
            }
            if ("APPLICABLE".equals(fields.get("reconstructionApplicability"))) {
                for (String key : List.of("reconstructionFlap", "reconstructionLocation", "reconstructionBorders",
                        "reconstructionMonitoringMethod", "reconstructionMonitoringSigns", "reconstructionLastResult",
                        "reconstructionLastResultAt", "reconstructionShiftChanges", "reconstructionFrequency",
                        "reconstructionOrders", "reconstructionJointReviewStatus", "reconstructionJointReviewAt",
                        "reconstructionJointReviewParticipants", "reconstructionJointReviewResult",
                        "reconstructionJointReviewReason")) {
                    table.addCell(cell(CARD_LABELS.getOrDefault(key, STRUCTURED_LABELS.getOrDefault(key, "Поле"))));
                    table.addCell(cell(valueLabel(fields.get(key))));
                }
            }
            document.add(table);
        }
    }

    private void operationalHistory(Document document, UUID id, int revision) {
        var noShows = jdbc.query("SELECT n.id, n.assignment_epoch, n.expected_doctor_id, e.actor_id, e.actor_role, "
                        + "e.reason, e.occurred_at FROM handover_no_show_events n JOIN handover_events e ON e.id = n.id "
                        + "WHERE n.handover_id = ? AND n.revision = ? ORDER BY n.assignment_epoch, n.id", (rs, index) ->
                        "НЕПРИБУТТЯ " + rs.getObject(1, UUID.class) + "; цикл=" + rs.getInt(2) + "; очікуваний лікар № "
                        + rs.getLong(3) + "; фактичний автор № " + rs.getLong(4) + "; роль=" + rs.getString(5)
                        + "; причина=" + text(rs.getString(6)) + "; час=" + rs.getTimestamp(7), id, revision);
        var assignments = jdbc.query("SELECT a.id, a.assignment_epoch, a.previous_doctor_id, a.doctor_id, "
                        + "a.resolves_no_show_id, e.actor_id, e.actor_role, e.reason, e.occurred_at FROM handover_recipient_assignments a "
                        + "JOIN handover_events e ON e.id = a.id WHERE a.handover_id = ? AND a.revision = ? ORDER BY a.assignment_epoch",
                (rs, index) -> "ПЕРЕПРИЗНАЧЕННЯ ПРИЙМАЧА " + rs.getObject(1, UUID.class) + "; цикл=" + rs.getInt(2)
                        + "; попередній лікар № " + rs.getLong(3) + "; лікар № " + rs.getLong(4) + "; закриває неприбуття "
                        + rs.getObject(5, UUID.class) + "; фактичний автор № " + rs.getLong(6) + "; роль=" + rs.getString(7)
                        + "; причина=" + text(rs.getString(8)) + "; час=" + rs.getTimestamp(9), id, revision);
        if (noShows.isEmpty() && assignments.isEmpty()) {
            document.add(new Paragraph("Жодного неприбуття або тимчасового перепризначення не зафіксовано в цій редакції."));
        }
        noShows.forEach(value -> document.add(new Paragraph(value).setKeepTogether(false)));
        assignments.forEach(value -> document.add(new Paragraph(value).setKeepTogether(false)));
        var escalations = jdbc.query("SELECT id, recipient_user_id, status, created_at, acknowledged_at, acknowledged_by "
                        + "FROM handover_no_show_escalations WHERE handover_id = ? AND revision = ? ORDER BY created_at, id",
                (rs, index) -> "Ескалація " + rs.getObject(1, java.util.UUID.class) + "; отримувач № "
                        + rs.getLong(2) + "; стан=" + rs.getString(3) + "; створено=" + rs.getTimestamp(4)
                        + "; ознайомлення=" + value(rs.getTimestamp(5)) + "; користувач № "
                        + value(rs.getObject(6, Long.class)), id, revision);
        escalations.forEach(value -> document.add(new Paragraph(value).setKeepTogether(false)));
    }

    private void history(Document document, UUID id, int revision) {
        var events = jdbc.query("SELECT id, action, actor_id, actor_role, reason, occurred_at FROM handover_events "
                        + "WHERE handover_id = ? AND revision = ? ORDER BY occurred_at, id", (rs, index) ->
                        rs.getObject(1, UUID.class) + "; " + rs.getString(2) + "; фактичний автор № " + rs.getLong(3) + "; роль="
                                + rs.getString(4) + "; причина=" + text(rs.getString(5)) + "; час=" + rs.getTimestamp(6),
                id, revision);
        if (events.isEmpty()) {
            document.add(new Paragraph("Додаткової історії подій немає; підтвердження вище залишаються чинними."));
        }
        events.forEach(value -> document.add(new Paragraph(value).setKeepTogether(false)));
    }

     private void tasks(Document document, UUID id, int revision) {
        var rows = jdbc.query("SELECT task_id, patient_id, episode_id, prescription_list_id, source, action, due_at, due_condition, responsible, "
                        + "status, reason, task_version, risks FROM handover_task_snapshots WHERE handover_id = ? AND revision = ? "
                        + "ORDER BY due_at NULLS LAST, task_id",
                (rs, index) -> new TaskSnapshotRow(rs.getObject(1, UUID.class), rs.getObject(2, Long.class),
                        rs.getObject(3, UUID.class), rs.getObject(4, UUID.class), rs.getString(5), rs.getString(6),
                        rs.getTimestamp(7) == null ? null : rs.getTimestamp(7).toInstant(), rs.getString(8),
                        rs.getString(9), rs.getString(10), rs.getString(11), rs.getLong(12), rs.getString(13)),
                id, revision);
        if (rows.isEmpty()) {
            document.add(new Paragraph("Жодного завдання не було зафіксовано в цій редакції. Це не означає, що клінічних "
                    + "завдань не існує: автоматичне джерело завдань недоступне."));
            return;
        }
        for (TaskSnapshotRow task : rows) {
            document.add(new Paragraph("Завдання № " + task.taskId() + "\nПацієнт № " + value(task.patientId())
                    + "\nЕпізод № " + value(task.episodeId()) + "\nЛисток № " + value(task.prescriptionListId())
                    + "\nДжерело: " + text(task.source())
                    + "\nДія: " + text(task.action()) + "\nСтрок: " + value(task.dueAt())
                    + "\nУмова: " + text(task.dueCondition()) + "\nВідповідальний: " + text(task.responsible())
                    + "\nСтатус на момент здачі: " + text(task.status()) + "\nПричина: " + text(task.reason())
                    + "\nОсобливості та ризики: " + text(task.risks())
                    + "\nВерсія завдання: " + task.taskVersion()
                    + "\nПримітка: здача фіксує цей знімок; пізніші зміни живого завдання його не переписують "
                    + "і не завершують клінічне завдання автоматично.").setKeepTogether(false));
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
        document.add(new Paragraph("Фактичні кількості лише з цієї зафіксованої редакції: карток пацієнтів=" + cards
                + "; знімків завдань=" + tasks + "; подій редакції=" + events + "; підтверджень=" + confirmations
                + "; явно включених доповнень=" + includedAmendments
                + ".\nІнші числові статистики (покриття, своєчасність, відсоток повноти) не обчислюються: потрібна сукупність "
                + "джерела недоступна, тому відсотки були б вигаданими. Відсутні значення друкуються як «Недоступно», "
                + "ніколи як нуль."));

        var changes = jdbc.query("SELECT id, source_event_id, episode_id, change_type, status, created_at, resolved_at, "
                        + "resolved_by, reason FROM handover_source_changes WHERE handover_id = ? AND revision = ? "
                        + "ORDER BY created_at, id", (rs, index) -> "Зміна джерела " + rs.getObject(1, UUID.class)
                        + "; подія джерела=" + rs.getObject(2, UUID.class) + "; епізод=" + value(rs.getObject(3, UUID.class))
                        + "; тип=" + rs.getString(4) + "; стан=" + rs.getString(5) + "; зафіксовано=" + rs.getTimestamp(6)
                        + "; вирішено=" + value(rs.getTimestamp(7)) + "; вирішив користувач № " + value(rs.getObject(8, Long.class))
                        + "; причина=" + text(rs.getString(9)), id, revision);
        if (changes.isEmpty()) {
            document.add(new Paragraph("Жодної відомої суттєвої зміни джерела не зафіксовано до фіксації редакції. "
                    + "Це не доказ, що зовнішнє джерело не змінювалося: безперервний моніторинг джерела недоступний."));
        } else {
            changes.forEach(value -> document.add(new Paragraph(value).setKeepTogether(false)));
        }
        document.add(new Paragraph("Походження: ручний резерв із явною атестацією лікаря. Автоматичне надходження ППР/джерел, "
                + "живі watermark-и та підтвердження доставки не сертифіковані в цьому середовищі. Оригінальна пам’ятка, аудит "
                + "і цей звіт залишаються окремими append-only ресурсами.").setKeepTogether(false));
    }

    private static String valueLabel(String value) {
        if (value == null || value.isBlank()) {
            return "Недоступно";
        }
        return VALUE_LABELS.getOrDefault(value, value);
    }

    private static String value(Object value) {
        return value == null ? "Недоступно" : value.toString();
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
        return value == null || value.isBlank() ? "Недоступно" : value;
    }

    /** Presentation-only localization; stored wire codes never change. */
    private static String statusLabel(String status) {
        return switch (status == null ? "" : status) {
            case "DRAFT" -> "Чернетка";
            case "READY_TO_SUBMIT" -> "Готова до здачі";
            case "AWAITING_ACCEPTANCE" -> "Очікує прийняття";
            case "RETURNED" -> "Повернута";
            case "COMPLETED" -> "Прийнята";
            default -> "Невідомий статус";
        };
    }

    private static void validate(ReportRequest request) {
        if (request == null || request.requestKey() == null || request.revision() < 1 || request.includedAmendments() == null
                || request.includedAmendments().stream().anyMatch(Objects::isNull)
                || request.includedAmendments().size() != request.includedAmendments().stream().distinct().count()) {
            throw failure(400, "VALIDATION_ERROR", "Потрібні ключ запиту, редакція і явний список підтверджених доповнень без повторів.");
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
            String episodeStatus, String ward, String bed, String inclusionReason, String content,
            UUID prescriptionListId, String prescriptionSnapshot) {}
    private record Amendment(UUID id, int originalRevision, long authorId, String authorRole, long responsibleDoctorId,
            String reason, String content, Instant createdAt, Instant submittedAt, long acknowledgedBy,
            String acknowledgedRole, Instant acknowledgedAt) {}
    private record TaskSnapshotRow(UUID taskId, Long patientId, UUID episodeId, UUID prescriptionListId, String source,
            String action, Instant dueAt, String dueCondition, String responsible, String status, String reason,
            long taskVersion, String risks) {}
}
