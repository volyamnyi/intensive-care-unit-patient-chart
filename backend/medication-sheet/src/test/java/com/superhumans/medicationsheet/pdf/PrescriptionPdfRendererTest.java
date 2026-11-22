package com.superhumans.medicationsheet.pdf;

import com.itextpdf.kernel.geom.Rectangle;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfPage;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.canvas.parser.EventType;
import com.itextpdf.kernel.pdf.canvas.parser.PdfCanvasProcessor;
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor;
import com.itextpdf.kernel.pdf.canvas.parser.data.IEventData;
import com.itextpdf.kernel.pdf.canvas.parser.data.TextRenderInfo;
import com.itextpdf.kernel.pdf.canvas.parser.filter.TextRegionEventFilter;
import com.itextpdf.kernel.pdf.canvas.parser.listener.FilteredTextEventListener;
import com.itextpdf.kernel.pdf.canvas.parser.listener.IEventListener;
import com.itextpdf.kernel.pdf.canvas.parser.listener.LocationTextExtractionStrategy;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PrescriptionPdfRendererTest {

    private static final PrescriptionPdfRenderer RENDERER = new PrescriptionPdfRenderer();

    @Test
    void onePagePlanIsOnePhysicalCyrillicLandscapePage() throws Exception {
        try (var doc = render(sheet("Аспірин", true, null))) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            var page = doc.getPage(1);
            assertThat(page.getPageSize().getWidth()).isGreaterThan(page.getPageSize().getHeight());
            var text = PdfTextExtractor.getTextFromPage(page).replaceAll("\\s+", " ");
            assertThat(text).contains("МЕДИЧНИЙ ЦЕНТР БЛАГОДІЙНОЇ ОРГАНІЗАЦІЇ",
                    "БЛАГОДІЙНИЙ ФОНД", "Ліцензія: МОЗ № 926 від 18.05.2023 р.",
                    "Медичний центр БО", "СУПЕРЛЮДИ", "79495, Львівська область, Львівський район,",
                    "м. Винники, вул. Івасюка, буд. 31", "МОЗ України", "Департамент охорони здоров’я",
                    "Ідентифікаційний код ЄДРПОУ", "МЕДИЧНА ДОКУМЕНТАЦІЯ", "003-4/о",
                    "Номер медичної картки", "стаціонарного хворого", "14085", "ЛИСТОК ЛІКАРСЬКИХ ПРИЗНАЧЕНЬ",
                    "Прізвище, ім’я, по батькові хворого", "Гаврилюк Олександр Тарасович",
                    "Відмітка про призначення та виконання", "Призначення", "Режим", "Підписи",
                    "Аспірин", "Ранок", "День", "Вечір", "Ніч", "25.07.26", "31.07.26");
            assertThat(text.replaceAll("\\s+", "")).contains("44803597");
        }
    }

    @Test
    void edrpouLabelIsLeftAlignedAndInstitutionHeadingsUseBoldFont() throws Exception {
        try (var doc = render(sheet("Аспірин", true, null))) {
            var page = doc.getPage(1);
            List<TextRenderInfo> text = text(page);
            TextRenderInfo label = text.stream()
                    .filter(info -> info.getText().equals("Ідентифікаційний код ЄДРПОУ"))
                    .findFirst().orElseThrow();
            float startX = label.getBaseline().getStartPoint().get(0);
            assertThat(startX).isCloseTo(PrescriptionPdfLayout.LEFT + PrescriptionPdfLayout.PAD,
                    org.assertj.core.data.Offset.offset(0.05f));

            assertThat(text.stream().filter(info -> info.getText().equals("МОЗ України"))
                    .map(TextRenderInfo::getFont).map(PdfFont::getFontProgram)
                    .map(program -> program.getFontNames().getFontName()))
                    .anySatisfy(fontName -> assertThat(fontName).contains("Bold"));
        }
    }

    @Test
    void sameRendererMintsSecondDocumentFonts() throws Exception {
        try (var first = render(sheet("Перший", true, null)); var second = render(sheet("Інший", true, null))) {
            assertThat(PdfTextExtractor.getTextFromPage(first.getPage(1))).contains("Перший").doesNotContain("Інший");
            assertThat(PdfTextExtractor.getTextFromPage(second.getPage(1))).contains("Інший").doesNotContain("Перший");
        }
    }

    @Test
    void executionOnlyPrintsItsOwnMarkAndLongExecutorUsernameInNurseSignatureRow() throws Exception {
        String login = "сестра-перевірка";
        var sheet = sheet("Препарат", false, login);
        try (var doc = render(sheet)) {
            var page = doc.getPage(1);
            var pair = sheet.rows().getFirst();
            float half = pair.pairHeight() / 2;
            assertThat(slotText(page, 0, pair.top(), half)).isEmpty();
            assertThat(slotText(page, 0, pair.top() + half, half)).isEqualTo("+");

            float footerHalf = 20 * PrescriptionPdfLayout.U;
            float doctorTop = sheet.geometry().footerTop();
            float nurseTop = doctorTop + footerHalf;
            assertThat(slotText(page, 0, doctorTop, footerHalf)).isEmpty();
            assertThat(slotText(page, 0, nurseTop, footerHalf)).isEqualTo(login);
            String text = PdfTextExtractor.getTextFromPage(page).replaceAll("\\s+", " ");
            assertThat(text).contains("Підписи", login)
                    .doesNotContain("С1", "Планова доза", "фактична доза", "введено", "виконавець:");
        }
    }

    @Test
    void plannedDoctorUsernameAppearsInDoctorSignatureRow() throws Exception {
        var date = LocalDate.of(2026, 7, 25);
        UUID doctorId = UUID.nameUUIDFromBytes("42".getBytes(Charset.defaultCharset()));
        var order = new PrescriptionPdfSnapshot.Order(UUID.randomUUID(), 0, "Препарат", null, null);
        var part = new PrescriptionPdfSnapshot.Part(UUID.randomUUID(), UUID.randomUUID(), "morning", "5 мг",
                true, false, false, false, doctorId.toString(), null);
        var snapshot = new PrescriptionPdfSnapshot(date, List.of(
                new PrescriptionPdfSnapshot.Row(order, date, part, null)));
        var header = new PrescriptionPdfPagePlan.Header("Тестовий заклад", "00123456", null, null,
                false, "Синтетичний пацієнт", "1001", "");
        var plan = new PrescriptionPdfPagePlanner().plan(snapshot, header, Map.of(doctorId, "doctor1"),
                null, null).getFirst();

        try (var doc = render(plan)) {
            float footerHalf = 20 * PrescriptionPdfLayout.U;
            float footerTop = plan.geometry().footerTop();
            assertThat(slotText(doc.getPage(1), 0, footerTop, footerHalf)).isEqualTo("doctor1");
            assertThat(slotText(doc.getPage(1), 0, footerTop + footerHalf, footerHalf)).isEmpty();
        }
    }

    private static String slotText(PdfPage page, int slot, float top, float height) {
        var rect = new Rectangle(PrescriptionPdfLayout.column(3 + slot),
                page.getPageSize().getHeight() - top - height, PrescriptionPdfLayout.SLOT, height);
        return PdfTextExtractor.getTextFromPage(page, new FilteredTextEventListener(
                new LocationTextExtractionStrategy(), new TextRegionEventFilter(rect))).strip();
    }

    private static List<TextRenderInfo> text(PdfPage page) {
        List<TextRenderInfo> result = new ArrayList<>();
        IEventListener listener = new IEventListener() {
            @Override
            public void eventOccurred(IEventData data, EventType type) {
                if (type == EventType.RENDER_TEXT) {
                    TextRenderInfo text = (TextRenderInfo) data;
                    text.preserveGraphicsState();
                    result.add(text);
                }
            }

            @Override
            public Set<EventType> getSupportedEvents() {
                return EnumSet.of(EventType.RENDER_TEXT);
            }
        };
        new PdfCanvasProcessor(listener).processPageContent(page);
        return result;
    }

    private static PdfDocument render(PrescriptionPdfPagePlan sheet) throws IOException {
        return new PdfDocument(new PdfReader(new ByteArrayInputStream(RENDERER.render(List.of(sheet)))));
    }

    private static PrescriptionPdfPagePlan sheet(String medicine, boolean planned, String login) {
        var date = LocalDate.of(2026, 7, 25);
        var order = new PrescriptionPdfSnapshot.Order(UUID.randomUUID(), 0, medicine, null, null);
        var part = new PrescriptionPdfSnapshot.Part(UUID.randomUUID(), UUID.randomUUID(), "morning", null,
                planned, false, false, false, null, null);
        UUID actor = UUID.randomUUID();
        var event = login == null ? null : new PrescriptionPdfSnapshot.Execution(UUID.randomUUID(), part.id(),
                actor, "Completed");
        var snapshot = new PrescriptionPdfSnapshot(date, List.of(new PrescriptionPdfSnapshot.Row(order, date, part, event)));
        var header = new PrescriptionPdfPagePlan.Header("МЕДИЧНИЙ ЦЕНТР БЛАГОДІЙНОЇ ОРГАНІЗАЦІЇ\n"
                + "\"БЛАГОДІЙНИЙ ФОНД \"СУПЕРЛЮДИ\"\n"
                + "Ліцензія: МОЗ № 926 від 18.05.2023 р.\n"
                + "Медичний центр БО «БФ «СУПЕРЛЮДИ»\n"
                + "79495, Львівська область, Львівський район,\n"
                + "м. Винники, вул. Івасюка, буд. 31", "44803597",
                "МОЗ України\nДепартамент охорони здоров’я", null,
                true, "Гаврилюк Олександр Тарасович", "14085", "");
        return new PrescriptionPdfPagePlanner().plan(snapshot, header,
                login == null ? Map.of() : Map.of(actor, login), null, null).getFirst();
    }
}
