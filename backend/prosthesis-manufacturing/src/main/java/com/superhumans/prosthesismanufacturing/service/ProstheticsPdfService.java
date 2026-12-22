package com.superhumans.prosthesismanufacturing.service;

import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.font.PdfFontFactory;
import com.itextpdf.kernel.geom.PageSize;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.io.font.PdfEncodings;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.borders.Border;
import com.itextpdf.layout.borders.SolidBorder;
import com.itextpdf.layout.element.Cell;
import com.itextpdf.layout.element.Paragraph;
import com.itextpdf.layout.element.Table;
import com.itextpdf.layout.element.Text;
import com.itextpdf.layout.properties.TextAlignment;
import com.itextpdf.layout.properties.UnitValue;
import com.superhumans.prosthesismanufacturing.entity.FlowInstance;
import com.superhumans.prosthesismanufacturing.entity.ProstheticsOrder;
import com.superhumans.prosthesismanufacturing.entity.ResourceUsage;
import com.superhumans.prosthesismanufacturing.entity.StepExecution;
import com.superhumans.prosthesismanufacturing.service.TemplateSnapshotParser.SnapshotElement;
import com.superhumans.prosthesismanufacturing.service.TemplateSnapshotParser.SnapshotStep;
import com.superhumans.prosthesismanufacturing.service.TemplateSnapshotParser.SnapshotTemplate;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Prosthetics flow reports. The order document itself is owned by MIS
 * (see limb-specific document SPI {@code documentUrl}); the application only
 * generates the executed-process final report and the failure report.
 */
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class ProstheticsPdfService {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    /** Lower-limb side checkboxes: both are always printed explicitly (Так/Ні). */
    private static final String LOWER_LIMB_SIDE_R_KEY = "f0000312-0000-0000-0000-000000000312";

    /**
     * Frontend-defined measurement keys (TP-UL-01/TP-UL-02): the diagram
     * fields (issue #465) plus the four additional millimetre fields below the
     * blank (issue #488). These never exist as snapshot elements, so the report
     * maps them to their human labels here instead of printing the raw key.
     */
    private static final Map<String, String> MEASUREMENT_KEY_LABELS = Map.ofEntries(
            Map.entry("chest_circumference", "Обхват грудей"),
            Map.entry("axilla_circumference", "Обхват пахви"),
            Map.entry("epicondyle_circumference", "Обхват надвиростків"),
            Map.entry("forearm_circumference", "Обхват передпліччя"),
            Map.entry("styloid_circumference", "Обхват шилоподібного відростка"),
            Map.entry("acromion_to_epicondyle", "Акроміон — надвиросток"),
            Map.entry("epicondyle_to_thumb_tip", "Надвиросток — кінчик великого пальця"),
            Map.entry("axilla_to_epicondyle", "Пахва — надвиросток"),
            Map.entry("epicondyle_to_styloid", "Надвиросток — шилоподібний відросток"),
            Map.entry("styloid_to_thumb_tip", "Шилоподібний відросток — кінчик великого пальця"),
            Map.entry("forearm_width", "Ширина передпліччя"),
            Map.entry("cast_height_at_epicondyle", "Висота гіпсу на надвиростку"),
            Map.entry("proximal_circumference", "Проксимальний обхват"),
            Map.entry("distal_circumference", "Дистальний обхват"),
            Map.entry("distal_forearm_circumference", "Дистальний обхват передпліччя"),
            Map.entry("mid_forearm_circumference", "Обхват середньої третини передпліччя"),
            Map.entry("proximal_forearm_circumference", "Проксимальний обхват передпліччя"),
            Map.entry("stump_forearm_width", "Ширина передпліччя (схема кукси)"),
            Map.entry("stump_cast_height_at_epicondyle", "Висота гіпсу на надвиростку (схема кукси)"),
            Map.entry("stump_proximal_forearm_circumference", "Проксимальний обхват передпліччя (схема кукси)"),
            Map.entry("stump_mid_forearm_circumference", "Обхват середньої третини передпліччя (схема кукси)"),
            Map.entry("stump_distal_forearm_circumference", "Дистальний обхват передпліччя (схема кукси)"),
            Map.entry("contralateral_forearm_length_mm",
                    "Довжина передпліччя контрлатеральної кінцівки (мм)"),
            Map.entry("contralateral_palm_circumference_mm",
                    "Обхват п'ястка контрлатеральної кінцівки (мм)"),
            Map.entry("epicondyle_cross_section_mm",
                    "Поперечний переріз в зоні надвиростків (мм)"),
            Map.entry("above_epicondyle_cross_section_mm",
                    "Поперечний переріз в зоні над надвиростками (мм)"),
            Map.entry("bilateral", "Білатеральний"));

    /** Optional upper-limb amputation side, stored as a single frontend key. */
    private static final String UPPER_LIMB_SIDE_KEY = "amputation_side";
    private static final String UPPER_LIMB_SIDE_LABEL = "Сторона ампутації";
    private static final Map<String, String> UPPER_LIMB_SIDE_LABELS = Map.of(
            "R", "Права",
            "L", "Ліва",
            "BILATERAL", "Білатеральний");
    private static final String LOWER_LIMB_SIDE_L_KEY = "f0000313-0000-0000-0000-000000000313";
    private static final List<String> LOWER_LIMB_SIDE_KEYS =
            List.of(LOWER_LIMB_SIDE_R_KEY, LOWER_LIMB_SIDE_L_KEY);

    public byte[] generateFinalReport(FlowInstance instance, ProstheticsOrder order,
                                      SnapshotTemplate snapshot, List<StepExecution> executions,
                                      List<ResourceUsage> resources) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Document doc = newDocument(out)) {
            PdfFont font = loadFont();
            PdfFont bold = loadBoldFont(font);
            title(doc, bold, "ЗВІТ ПРО ВИКОНАННЯ ТЕХНОЛОГІЧНОГО ПРОЦЕСУ");
            infoLine(doc, font, "Екземпляр процесу", instance.getId().toString());
            infoLine(doc, font, "Замовлення", order.displayOrderNumber());
            infoLine(doc, font, "Пацієнт", patientName(order));
            infoLine(doc, font, "Шаблон", snapshot.getName() == null ? "—"
                    : snapshot.getName() + " v" + snapshot.getVersion());
            infoLine(doc, font, "Статус", instance.getStatus() == null ? "—" : instance.getStatus().name());
            infoLine(doc, font, "Початок", fmtDateTime(instance.getStartTime()));
            infoLine(doc, font, "Завершення", fmtDateTime(instance.getEndTime()));
            infoLine(doc, font, "Активний час",
                    instance.getTotalActiveSeconds() == null ? "0" : formatDuration(instance.getTotalActiveSeconds()));
            infoLine(doc, font, "Простої",
                    instance.getTotalIdleSeconds() == null ? "0" : formatDuration(instance.getTotalIdleSeconds()));

            Map<UUID, SnapshotStep> stepsById = indexSteps(snapshot);
            for (StepExecution execution : executions) {
                doc.add(new Paragraph("Крок «" + stepName(stepsById, execution.getStepId()) + "»"
                        + " (спроба " + execution.getAttemptNumber() + ", "
                        + execution.getStatus().name() + ")")
                        .setFont(bold).setFontSize(10));
                for (Map.Entry<String, String> entry : valueSummary(stepsById, execution).entrySet()) {
                    doc.add(new Paragraph(entry.getKey() + ": " + entry.getValue())
                            .setFont(font).setFontSize(10).setMarginLeft(12));
                }
            }
            if (resources != null && !resources.isEmpty()) {
                doc.add(new Paragraph("Витрати матеріалів").setFont(bold).setFontSize(11));
                for (ResourceUsage usage : resources) {
                    doc.add(new Paragraph(usage.getMaterial() + ": "
                            + (usage.getQty() == null ? BigDecimal.ZERO : usage.getQty()) + " "
                            + (usage.getUnit() == null ? "" : usage.getUnit()))
                            .setFont(font).setFontSize(10).setMarginLeft(12));
                }
            }
            signatureLine(doc, font, "Виконавець (протезист)");
            signatureLine(doc, font, "Адміністратор виробництва");
        }
        return out.toByteArray();
    }

    public byte[] generateFailureReport(FlowInstance instance, ProstheticsOrder order,
                                        SnapshotTemplate snapshot, String category, String description) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Document doc = newDocument(out)) {
            PdfFont font = loadFont();
            PdfFont bold = loadBoldFont(font);
            title(doc, bold, "ЗВІТ ПРО НЕВИКОНАННЯ");
            infoLine(doc, font, "Екземпляр процесу", instance.getId().toString());
            infoLine(doc, font, "Замовлення", order.displayOrderNumber());
            infoLine(doc, font, "Пацієнт", patientName(order));
            infoLine(doc, font, "Шаблон", snapshot.getName() == null ? "—"
                    : snapshot.getName() + " v" + snapshot.getVersion());
            infoLine(doc, font, "Категорія невідповідності", category == null ? "—" : category);
            infoLine(doc, font, "Опис", description == null ? "—" : description);
            infoLine(doc, font, "Статус", instance.getStatus() == null ? "—" : instance.getStatus().name());
            infoLine(doc, font, "Початок", fmtDateTime(instance.getStartTime()));
            infoLine(doc, font, "Завершення", fmtDateTime(instance.getEndTime()));
            signatureLine(doc, font, "Виконавець (протезист)");
        }
        return out.toByteArray();
    }

    private Document newDocument(ByteArrayOutputStream out) {
        PdfWriter writer = new PdfWriter(out);
        PdfDocument pdf = new PdfDocument(writer);
        Document doc = new Document(pdf, PageSize.A4);
        doc.setMargins(40, 40, 40, 40);
        return doc;
    }

    private void title(Document doc, PdfFont bold, String text) {
        doc.add(new Paragraph(text).setFont(bold).setFontSize(16)
                .setTextAlignment(TextAlignment.CENTER));
        doc.add(new Paragraph("").setFontSize(6));
    }

    private void infoLine(Document doc, PdfFont font, String key, String value) {
        doc.add(new Paragraph(key + ": " + (value == null ? "—" : value)).setFont(font).setFontSize(10));
    }

    private void signatureLine(Document doc, PdfFont font, String label) {
        doc.add(new Paragraph("").setFont(font).setFontSize(16));
        doc.add(new Table(UnitValue.createPercentArray(1)).useAllAvailableWidth()
                .addCell(new Cell()
                        .add(new Paragraph(label).setFont(font).setFontSize(10))));
        doc.add(new Paragraph("__________________________").setFont(font).setFontSize(10));
    }

    private String patientName(ProstheticsOrder order) {
        return order.getPatient() == null ? "—"
                : order.getPatient().getPib() + (order.getPatient().getBirthDate() == null ? ""
                : " (" + order.getPatient().getBirthDate().format(DATE_FORMAT) + ")");
    }

    private Map<UUID, SnapshotStep> indexSteps(SnapshotTemplate snapshot) {
        Map<UUID, SnapshotStep> map = new LinkedHashMap<>();
        if (snapshot.getStages() == null) {
            return map;
        }
        snapshot.getStages().forEach(stage -> {
            if (stage.getSteps() != null) {
                stage.getSteps().forEach(step -> map.put(step.getId(), step));
            }
        });
        return map;
    }

    private String stepName(Map<UUID, SnapshotStep> stepsById, UUID stepId) {
        SnapshotStep step = stepsById.get(stepId);
        return step == null || step.getName() == null ? stepId.toString() : step.getName();
    }

    private Map<String, String> valueSummary(Map<UUID, SnapshotStep> stepsById, StepExecution execution) {
        Map<String, String> result = new LinkedHashMap<>();
        if (execution.getValues() == null || execution.getValues().isBlank()) {
            return result;
        }
        Map<String, Object> values;
        try {
            values = new tools.jackson.databind.ObjectMapper()
                    .readValue(execution.getValues(),
                            new tools.jackson.core.type.TypeReference<LinkedHashMap<String, Object>>() {
                            });
        } catch (Exception e) {
            return Map.of("Значення", execution.getValues());
        }
        SnapshotStep step = stepsById.get(execution.getStepId());
        Map<String, SnapshotElement> elementsById = new LinkedHashMap<>();
        if (step != null && step.getElements() != null) {
            for (SnapshotElement element : step.getElements()) {
                elementsById.put(element.getId().toString(), element);
            }
        }
        // Side checkboxes are printed explicitly for both sides: R — Так/Ні, L — Так/Ні.
        Set<String> consumedKeys = new HashSet<>();
        for (String sideKey : LOWER_LIMB_SIDE_KEYS) {
            SnapshotElement element = elementsById.get(sideKey);
            if (element != null && "CHECKBOX".equals(element.getElementType())) {
                result.put(element.getLabel(),
                        Boolean.TRUE.equals(values.get(sideKey)) ? "Так" : "Ні");
                consumedKeys.add(sideKey);
            }
        }
        // Upper-limb side (issue #488): a single R/L/BILATERAL code translated
        // to a human label; absent or blank values are not printed.
        Object upperLimbSide = values.get(UPPER_LIMB_SIDE_KEY);
        if (upperLimbSide != null) {
            String sideText = String.valueOf(upperLimbSide).trim();
            if (!sideText.isEmpty()) {
                result.put(UPPER_LIMB_SIDE_LABEL,
                        UPPER_LIMB_SIDE_LABELS.getOrDefault(sideText, sideText));
                consumedKeys.add(UPPER_LIMB_SIDE_KEY);
            }
        }
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            if (consumedKeys.contains(entry.getKey())) {
                continue;
            }
            Object value = entry.getValue();
            // Absent/blank values are never rendered as "0"/"null" — only actually
            // filled values appear in the report (issue #465).
            if (value == null) {
                continue;
            }
            if (value instanceof String s && s.isBlank()) {
                continue;
            }
            SnapshotElement element = elementsById.get(entry.getKey());
            String label = element == null
                    ? MEASUREMENT_KEY_LABELS.getOrDefault(entry.getKey(), entry.getKey())
                    : element.getLabel();
            result.put(label, formatSummaryValue(element, value));
        }
        return result;
    }

    private String formatSummaryValue(SnapshotElement element, Object value) {
        if (value instanceof Boolean bool) {
            return bool ? "Так" : "Ні";
        }
        if (element != null && LOWER_LIMB_SIDE_KEYS.contains(element.getId().toString())
                && element.getUnit() != null && !element.getUnit().isBlank()) {
            return value + " " + element.getUnit();
        }
        return String.valueOf(value);
    }

    private String fmtDateTime(java.time.LocalDateTime dateTime) {
        return dateTime == null ? "—" : dateTime.format(DATE_TIME_FORMAT);
    }

    private String formatDuration(Long seconds) {
        long total = seconds == null ? 0L : seconds;
        long hours = total / 3600;
        long minutes = (total % 3600) / 60;
        long secs = total % 60;
        return hours + " год " + minutes + " хв " + secs + " с";
    }

    // Single bundled-font source (#427 item 6, #412 item 1): the old
    // per-renderer fallback chains (OS paths, Helvetica) are gone — a missing
    // bundle fails fast instead of rendering blank Ukrainian text.
    private PdfFont loadFont() {
        return com.superhumans.util.PdfFonts.regular();
    }

    private PdfFont loadBoldFont(PdfFont regular) {
        return com.superhumans.util.PdfFonts.bold();
    }
}
