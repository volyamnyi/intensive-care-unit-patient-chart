package com.superhumans.prosthesismanufacturing.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.superhumans.exception.BadRequestException;
import com.superhumans.prosthesismanufacturing.dto.FlowInstanceResponse;
import com.superhumans.prosthesismanufacturing.dto.InstanceCreateRequest;
import com.superhumans.prosthesismanufacturing.dto.PauseRequest;
import com.superhumans.prosthesismanufacturing.dto.StepCompleteRequest;
import com.superhumans.prosthesismanufacturing.entity.FlowInstanceStatus;
import com.superhumans.prosthesismanufacturing.entity.OrderStatus;
import com.superhumans.prosthesismanufacturing.entity.PauseCategory;
import com.superhumans.prosthesismanufacturing.entity.ProductType;
import com.superhumans.prosthesismanufacturing.entity.ProstheticsOrder;
import com.superhumans.prosthesismanufacturing.entity.ProstheticsPatient;
import com.superhumans.prosthesismanufacturing.service.FlowInstanceService;
import jakarta.persistence.EntityManagerFactory;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issue #488 — real-service persistence of the upper-limb measurement contract.
 *
 * <p>Uses the seeded ACTIVE templates TP-UL-01 (c0000001, prosth/037) and
 * TP-UL-02 (c0000004, prosth/039 + prosth/040). Both measurement steps are
 * frontend-key steps: the values are stored verbatim in
 * {@code prosthetics_step_executions.values}; no schema migration is involved.
 */
@SpringBootTest(properties = "app.seed-data.enabled=false")
@Transactional("prosthTransactionManager")
class UpperLimbMeasurementIntegrationTest {

    private static final UUID UL01_TEMPLATE_ID =
            UUID.fromString("c0000001-0000-0000-0000-000000000001");
    private static final UUID UL02_TEMPLATE_ID =
            UUID.fromString("c0000004-0000-0000-0000-000000000004");
    private static final UUID UL01_STEP_ID =
            UUID.fromString("e0000002-0000-0000-0000-000000000002");
    private static final UUID UL02_STEP_ID =
            UUID.fromString("e0000100-0000-0000-0000-000000000100");
    private static final Long USER_ID = 77L;

    @Autowired
    @Qualifier("prosthEntityManagerFactory")
    private EntityManagerFactory emf;

    private TestEm em;

    @Autowired
    private FlowInstanceService instanceService;

    @BeforeEach
    void setUp() {
        em = new TestEm(EntityManagerFactoryUtils.getTransactionalEntityManager(emf));
    }

    private FlowInstanceResponse startInstance(UUID templateId) {
        ProstheticsPatient patient = ProstheticsPatient.builder()
                .pib("UL Measurement " + UUID.randomUUID().toString().substring(0, 8))
                .build();
        em.persistAndFlush(patient);

        ProstheticsOrder order = ProstheticsOrder.builder()
                .orderNumber("PR-UL-" + UUID.randomUUID().toString().substring(0, 8))
                .patient(patient)
                .prosthesisType("Протез передпліччя")
                .productType(ProductType.UPPER_LIMB)
                .status(OrderStatus.NEW)
                .build();
        em.persistAndFlush(order);

        var created = instanceService.create(new InstanceCreateRequest(order.getId(), templateId), USER_ID);
        return instanceService.start(created.getId(), USER_ID);
    }

    @Test
    void otherPauseReasonSurvivesReloadUntilResume() {
        for (UUID templateId : java.util.List.of(UL01_TEMPLATE_ID, UL02_TEMPLATE_ID)) {
            UUID id = startInstance(templateId).getId();
            instanceService.pause(id, new PauseRequest(PauseCategory.OTHER, "  Перенесено візит  "), USER_ID);
            em.flush();
            em.clear();
            FlowInstanceResponse paused = instanceService.get(id, USER_ID, false);
            assertThat(paused.getPauseCategory()).isEqualTo("OTHER");
            assertThat(paused.getPauseNote()).isEqualTo("Перенесено візит");
            instanceService.resume(id, USER_ID);
            em.flush();
            em.clear();
            FlowInstanceResponse resumed = instanceService.get(id, USER_ID, false);
            assertThat(resumed.getPauseCategory()).isNull();
            assertThat(resumed.getPauseNote()).isNull();
        }
    }

    @Test
    void ul02StageSixKeepsPpeWithLaminationThenProcessing() {
        var started = startInstance(UL02_TEMPLATE_ID);
        var snapshot = new tools.jackson.databind.ObjectMapper().valueToTree(
                instanceService.getSnapshot(started.getId(), USER_ID, false));
        var steps = snapshot.at("/stages/5/steps");
        assertThat(steps.size()).isEqualTo(3);
        assertThat(steps.at("/1/name").asString()).isEqualTo("Ламінація зовнішньої несучої гільзи");
        assertThat(steps.at("/1/elements/0/label").asString()).isEqualTo("ЗІЗ: Ламінація");
        assertThat(steps.at("/1/elements/1/label").asString()).contains("нітрилові рукавички");
        assertThat(steps.at("/2/name").asString()).isEqualTo("Обробка зовнішньої несучої гільзи");
        assertThat(steps.at("/2/elements/0/label").asString()).isEqualTo("ЗІЗ: Обробка гільзи");
        assertThat(steps.at("/2/elements/1/label").asString()).contains("захисні окуляри");
    }

    private FlowInstanceResponse completeStartStep(FlowInstanceResponse started, String values) {
        assertThat(started.getCurrentExecutionId()).isNotNull();
        return instanceService.completeStep(
                started.getId(),
                started.getCurrentExecutionId(),
                new StepCompleteRequest(values, null),
                USER_ID);
    }

    private String ul01Values(String sideJson) {
        return """
                {"chest_circumference":"18","axilla_circumference":"24","forearm_circumference":"20",
                 "ppe-measurement-non-sterile-gloves":true%s,
                 "contralateral_forearm_length_mm":"250",
                 "contralateral_palm_circumference_mm":"210",
                 "epicondyle_cross_section_mm":"95",
                 "above_epicondyle_cross_section_mm":"100"}
                """.formatted(sideJson);
    }

    private String ul02Values(String sideJson) {
        return """
                {"chest_circumference":"18","axilla_circumference":"24","forearm_circumference":"20"%s,
                 "contralateral_forearm_length_mm":"250",
                 "contralateral_palm_circumference_mm":"210",
                 "epicondyle_cross_section_mm":"95",
                 "above_epicondyle_cross_section_mm":"100"}
                """.formatted(sideJson);
    }

    @Test
    void ul01Measurement_persistsSideAndExtraMillimetreFields() {
        var started = startInstance(UL01_TEMPLATE_ID);
        assertThat(started.getCurrentStepId()).isEqualTo(UL01_STEP_ID);

        var after = completeStartStep(started, ul01Values(",\"amputation_side\":\"L\""));

        assertThat(after.getPriorStepValues()).containsKey(UL01_STEP_ID);
        String saved = after.getPriorStepValues().get(UL01_STEP_ID);
        assertThat(saved)
                .contains("\"amputation_side\":\"L\"")
                .contains("\"contralateral_forearm_length_mm\":\"250\"")
                .contains("\"contralateral_palm_circumference_mm\":\"210\"")
                .contains("\"epicondyle_cross_section_mm\":\"95\"")
                .contains("\"above_epicondyle_cross_section_mm\":\"100\"");
    }

    @Test
    void ul02Measurement_reloadsDistinctStumpAndForearmValues() throws Exception {
        var started = startInstance(UL02_TEMPLATE_ID);
        completeStartStep(started, """
                {"stump_cast_height_at_epicondyle":"3","cast_height_at_epicondyle":"7",
                 "stump_forearm_width":"42"}
                """);
        em.flush();
        em.clear();
        String saved = instanceService.get(started.getId(), USER_ID, false).getPriorStepValues().get(UL02_STEP_ID);
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        assertThat(mapper.readTree(saved)).isEqualTo(mapper.readTree("""
                {"stump_cast_height_at_epicondyle":"3","cast_height_at_epicondyle":"7",
                 "stump_forearm_width":"42"}
                """));
    }

    @Test
    void ul02Measurement_persistsSideAndExtraMillimetreFields() {
        var started = startInstance(UL02_TEMPLATE_ID);
        assertThat(started.getCurrentStepId()).isEqualTo(UL02_STEP_ID);

        var after = completeStartStep(started, ul02Values(",\"amputation_side\":\"BILATERAL\""));

        assertThat(after.getPriorStepValues()).containsKey(UL02_STEP_ID);
        String saved = after.getPriorStepValues().get(UL02_STEP_ID);
        assertThat(saved)
                .contains("\"amputation_side\":\"BILATERAL\"")
                .contains("\"contralateral_forearm_length_mm\":\"250\"")
                .contains("\"above_epicondyle_cross_section_mm\":\"100\"");
    }

    @Test
    void legacyPayloadWithoutNewKeysStillCompletesBothRoutes() {
        var ul01Started = startInstance(UL01_TEMPLATE_ID);
        var ul01After = completeStartStep(ul01Started, """
                {"chest_circumference":"18","axilla_circumference":"24","forearm_circumference":"20",
                 "ppe-measurement-non-sterile-gloves":true}
                """);
        assertThat(ul01After.getStatus()).isEqualTo(FlowInstanceStatus.IN_PROGRESS.name());
        assertThat(ul01After.getPriorStepValues()).containsKey(UL01_STEP_ID);

        var ul02Started = startInstance(UL02_TEMPLATE_ID);
        var ul02After = completeStartStep(ul02Started, """
                {"chest_circumference":"18","axilla_circumference":"24","forearm_circumference":"20"}
                """);
        assertThat(ul02After.getStatus()).isEqualTo(FlowInstanceStatus.IN_PROGRESS.name());
        assertThat(ul02After.getPriorStepValues()).containsKey(UL02_STEP_ID);
    }

    @Test
    void invalidSideIsRejectedAndExecutionCanBeRetried() {
        var started = startInstance(UL02_TEMPLATE_ID);

        assertThatThrownBy(() -> completeStartStep(started, ul02Values(",\"amputation_side\":\"INVALID\"")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("сторони ампутації");

        var after = completeStartStep(started, ul02Values(",\"amputation_side\":\"R\""));
        assertThat(after.getPriorStepValues()).containsKey(UL02_STEP_ID);
    }

    @Test
    void nonNumericExtraFieldIsRejected() {
        var started = startInstance(UL02_TEMPLATE_ID);

        String values = """
                {"chest_circumference":"18","axilla_circumference":"24","forearm_circumference":"20",
                 "contralateral_forearm_length_mm":"abc"}
                """;
        assertThatThrownBy(() -> completeStartStep(started, values))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("числовими");
    }

    @Test
    void sideAndExtrasDoNotSatisfyTheThreeDiagramRule() {
        var started = startInstance(UL02_TEMPLATE_ID);

        String values = """
                {"chest_circumference":"18","axilla_circumference":"24",
                 "amputation_side":"R",
                 "contralateral_forearm_length_mm":"250",
                 "contralateral_palm_circumference_mm":"210",
                 "epicondyle_cross_section_mm":"95",
                 "above_epicondyle_cross_section_mm":"100"}
                """;
        assertThatThrownBy(() -> completeStartStep(started, values))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("щонайменше 3");
    }

    @Test
    void ul01WithoutPpeIsRejected() {
        var started = startInstance(UL01_TEMPLATE_ID);

        String values = """
                {"chest_circumference":"18","axilla_circumference":"24","forearm_circumference":"20",
                 "amputation_side":"R"}
                """;
        assertThatThrownBy(() -> completeStartStep(started, values))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Нестерильні оглядові нітрилові рукавички");
    }
}