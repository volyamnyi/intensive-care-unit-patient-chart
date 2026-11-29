package com.superhumans.prosthesismanufacturing.service;

import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor;
import com.superhumans.prosthesismanufacturing.entity.FlowInstance;
import com.superhumans.prosthesismanufacturing.entity.FlowInstanceStatus;
import com.superhumans.prosthesismanufacturing.entity.ProductType;
import com.superhumans.prosthesismanufacturing.entity.ProstheticsOrder;
import com.superhumans.prosthesismanufacturing.entity.ProstheticsPatient;
import com.superhumans.prosthesismanufacturing.entity.StepExecution;
import com.superhumans.prosthesismanufacturing.entity.StepExecutionStatus;
import com.superhumans.prosthesismanufacturing.service.TemplateSnapshotParser.SnapshotStage;
import com.superhumans.prosthesismanufacturing.service.TemplateSnapshotParser.SnapshotStep;
import com.superhumans.prosthesismanufacturing.service.TemplateSnapshotParser.SnapshotTemplate;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ProstheticsPdfServiceTest {

    private final ProstheticsPdfService service = new ProstheticsPdfService();

    private ProstheticsOrder lowerLimbOrder(String orderNumber) {
        return ProstheticsOrder.builder()
                .orderNumber(orderNumber)
                .prosthesisType("Протез гомілки")
                .productType(ProductType.LOWER_LIMB)
                .patient(ProstheticsPatient.builder()
                        .pib("Тест Пацієнт")
                        .birthDate(LocalDate.of(1990, 1, 1))
                        .build())
                .build();
    }

    @Test
    void lowerLimbOrderGeneratesFinalReport() throws Exception {
        FlowInstance instance = FlowInstance.builder()
                .status(FlowInstanceStatus.IN_PROGRESS)
                .startTime(LocalDate.of(2026, 8, 31).atTime(10, 0))
                .templateSnapshot("{\"stages\":[]}")
                .build();
        instance.setId(UUID.randomUUID());
        ProstheticsOrder order = lowerLimbOrder("PR-LL-02-0001");
        SnapshotTemplate snapshot = SnapshotTemplate.builder()
                .name("TP-LL-02")
                .version(1)
                .build();

        byte[] pdf = service.generateFinalReport(instance, order, snapshot, List.of(), List.of());

        assertThat(pdf).startsWith(new byte[]{'%', 'P', 'D', 'F'});
        try (PdfDocument doc = new PdfDocument(new PdfReader(new ByteArrayInputStream(pdf)))) {
            String text = PdfTextExtractor.getTextFromPage(doc.getPage(1));
            assertThat(text).contains("ЗВІТ ПРО ВИКОНАННЯ ТЕХНОЛОГІЧНОГО ПРОЦЕСУ");
            assertThat(text).contains("TP-LL-02");
            assertThat(text).contains("PR-LL-02-0001");
            assertThat(text).contains(instance.getId().toString());
            assertThat(text).contains("Тест Пацієнт");
            assertThat(text).contains("IN_PROGRESS");
        }
    }

    @Test
    void failureReport_containsFailReasonAndCategory() throws Exception {
        FlowInstance instance = FlowInstance.builder()
                .status(FlowInstanceStatus.FAILED)
                .startTime(LocalDate.of(2026, 8, 31).atTime(10, 0))
                .templateSnapshot("{\"stages\":[]}")
                .build();
        instance.setId(UUID.randomUUID());
        ProstheticsOrder order = lowerLimbOrder("PR-LL-02-0002");
        SnapshotTemplate snapshot = SnapshotTemplate.builder()
                .name("TP-LL-02")
                .version(1)
                .build();

        byte[] pdf = service.generateFailureReport(instance, order, snapshot, "MATERIAL_DEFECT", "Гільза тріснула");

        assertThat(pdf).startsWith(new byte[]{'%', 'P', 'D', 'F'});
        try (PdfDocument doc = new PdfDocument(new PdfReader(new ByteArrayInputStream(pdf)))) {
            String text = PdfTextExtractor.getTextFromPage(doc.getPage(1));
            assertThat(text).contains("ЗВІТ ПРО НЕВИКОНАННЯ");
            assertThat(text).contains("MATERIAL_DEFECT");
            assertThat(text).contains("Гільза тріснула");
        }
    }

    @Test
    void upperLimbMeasurementLabelsAndSideArePrinted() throws Exception {
        UUID stepId = UUID.fromString("e0000100-0000-0000-0000-000000000100");
        FlowInstance instance = FlowInstance.builder()
                .status(FlowInstanceStatus.IN_PROGRESS)
                .startTime(LocalDate.of(2026, 8, 31).atTime(10, 0))
                .templateSnapshot("{\"stages\":[]}")
                .build();
        instance.setId(UUID.randomUUID());
        SnapshotTemplate snapshot = upperLimbSnapshot(stepId);
        StepExecution execution = StepExecution.builder()
                .stepId(stepId)
                .attemptNumber(1)
                .status(StepExecutionStatus.COMPLETED)
                .values("""
                        {"amputation_side":"R",
                         "contralateral_forearm_length_mm":"250",
                         "contralateral_palm_circumference_mm":"210",
                         "epicondyle_cross_section_mm":"95",
                         "above_epicondyle_cross_section_mm":"100",
                         "chest_circumference":"18"}
                        """)
                .build();

        byte[] pdf = service.generateFinalReport(
                instance, lowerLimbOrder("PR-UL-02-0001"), snapshot, List.of(execution), List.of());

        assertThat(pdf).startsWith(new byte[]{'%', 'P', 'D', 'F'});
        try (PdfDocument doc = new PdfDocument(new PdfReader(new ByteArrayInputStream(pdf)))) {
            String text = PdfTextExtractor.getTextFromPage(doc.getPage(1));
            assertThat(text).contains("Сторона ампутації: Права");
            assertThat(text).contains("Довжина передпліччя контрлатеральної кінцівки (мм)");
            assertThat(text).contains("250");
            assertThat(text).contains("Обхват п'ястка контрлатеральної кінцівки (мм)");
            assertThat(text).contains("210");
            assertThat(text).contains("Поперечний переріз в зоні надвиростків (мм)");
            assertThat(text).contains("95");
            assertThat(text).contains("Поперечний переріз в зоні над надвиростками (мм)");
            assertThat(text).contains("100");
            assertThat(text).contains("Обхват грудей: 18");
            assertThat(text).doesNotContain("amputation_side");
            assertThat(text).doesNotContain("contralateral_forearm_length_mm");
        }
    }

    @Test
    void upperLimbBlankMeasurementsAreNotPrinted() throws Exception {
        UUID stepId = UUID.fromString("e0000100-0000-0000-0000-000000000100");
        FlowInstance instance = FlowInstance.builder()
                .status(FlowInstanceStatus.IN_PROGRESS)
                .startTime(LocalDate.of(2026, 8, 31).atTime(10, 0))
                .templateSnapshot("{\"stages\":[]}")
                .build();
        instance.setId(UUID.randomUUID());
        SnapshotTemplate snapshot = upperLimbSnapshot(stepId);
        StepExecution execution = StepExecution.builder()
                .stepId(stepId)
                .attemptNumber(1)
                .status(StepExecutionStatus.COMPLETED)
                .values("""
                        {"amputation_side":"BILATERAL","chest_circumference":"18",
                         "contralateral_forearm_length_mm":"",
                         "contralateral_palm_circumference_mm":"   "}
                        """)
                .build();

        byte[] pdf = service.generateFinalReport(
                instance, lowerLimbOrder("PR-UL-02-0002"), snapshot, List.of(execution), List.of());

        try (PdfDocument doc = new PdfDocument(new PdfReader(new ByteArrayInputStream(pdf)))) {
            String text = PdfTextExtractor.getTextFromPage(doc.getPage(1));
            assertThat(text).contains("Сторона ампутації: Білатеральний");
            assertThat(text).contains("Обхват грудей: 18");
            assertThat(text).doesNotContain("Довжина передпліччя контрлатеральної кінцівки");
            assertThat(text).doesNotContain("Обхват п'ястка контрлатеральної кінцівки");
            assertThat(text).doesNotContain("contralateral_forearm_length_mm");
        }
    }

    private SnapshotTemplate upperLimbSnapshot(UUID stepId) {
        return SnapshotTemplate.builder()
                .name("TP-UL-02")
                .version(1)
                .productType("UPPER_LIMB")
                .stages(List.of(SnapshotStage.builder()
                        .id(UUID.randomUUID())
                        .name("Зняття мірок та виготовлення гіпсового негатива")
                        .steps(List.of(SnapshotStep.builder()
                                .id(stepId)
                                .name("Зняття мірок (з пацієнтом)")
                                .stepType("MEASUREMENT")
                                .mandatory(true)
                                .allowBackward(true)
                                .autoStartTimer(true)
                                .normDurationMin(15)
                                .elements(List.of())
                                .build()))
                        .build()))
                .build();
    }
}
