package com.superhumans.prosthesismanufacturing.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.superhumans.exception.BadRequestException;
import com.superhumans.prosthesismanufacturing.service.TemplateSnapshotParser.SnapshotStep;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/**
 * Issue #488 — the upper-limb measurement contract shared by TP-UL-01
 * (e0000002) and TP-UL-02 (e0000100): optional amputation side, four optional
 * millimetre fields, and the ≥3 rule over the approved diagram keys only.
 */
class TpUlMeasurementValidationUnitTest {

    private static final UUID UL01_STEP_ID =
            UUID.fromString("e0000002-0000-0000-0000-000000000002");
    private static final UUID UL02_STEP_ID =
            UUID.fromString("e0000100-0000-0000-0000-000000000100");

    private FlowInstanceService service;

    @BeforeEach
    void setUp() {
        // Only validateValues is needed — other deps can be null for this test.
        service = new FlowInstanceService(
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                new ObjectMapper());
    }

    private SnapshotStep measurementStep(UUID id) {
        return SnapshotStep.builder()
                .id(id)
                .name("Зняття мірок (з пацієнтом)")
                .stepType("MEASUREMENT")
                .mandatory(true)
                .allowBackward(true)
                .autoStartTimer(true)
                .normDurationMin(15)
                .elements(List.of())
                .build();
    }

    private SnapshotStep ul01Step() {
        return measurementStep(UL01_STEP_ID);
    }

    private SnapshotStep ul02Step() {
        return measurementStep(UL02_STEP_ID);
    }

    @Test
    void onlyUl02CountsTheIndependentStumpInputs() {
        String values = """
                {"stump_forearm_width":"12","stump_cast_height_at_epicondyle":"3",
                 "stump_distal_forearm_circumference":"24","ppe-measurement-non-sterile-gloves":true}
                """;
        assertThatCode(() -> service.validateValues(values, ul02Step())).doesNotThrowAnyException();
        assertThatThrownBy(() -> service.validateValues(values, ul01Step())).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.validateValues(values.replace("24", "abc"), ul02Step()))
                .isInstanceOf(BadRequestException.class);
    }

    private String ul01Values(String extraJson) {
        return """
                {"chest_circumference":"18","axilla_circumference":"24",
                 "forearm_circumference":"20","ppe-measurement-non-sterile-gloves":true%s}
                """.formatted(extraJson);
    }

    private String ul02BasePayload(String extraJson) {
        return """
                {"chest_circumference":"18","axilla_circumference":"24",
                 "forearm_circumference":"20"%s}
                """.formatted(extraJson);
    }

    private String ul02Values(String extraJson) {
        return """
                {"chest_circumference":"18","axilla_circumference":"24",
                 "forearm_circumference":"20"%s,
                 "contralateral_forearm_length_mm":"250",
                 "contralateral_palm_circumference_mm":"210",
                 "epicondyle_cross_section_mm":"95",
                 "above_epicondyle_cross_section_mm":"100"}
                """.formatted(extraJson);
    }

    @Test
    void ul01Measurement_threeDiagramValuesWithPpePasses() {
        assertThatCode(() -> service.validateValues(ul01Values(""), ul01Step()))
                .doesNotThrowAnyException();
    }

    @Test
    void ul01Measurement_withoutPpeFails() {
        String values = """
                {"chest_circumference":"18","axilla_circumference":"24","forearm_circumference":"20"}
                """;
        assertThatThrownBy(() -> service.validateValues(values, ul01Step()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Нестерильні оглядові нітрилові рукавички");
    }

    @Test
    void ul01Measurement_ppeDoesNotCountTowardsThreshold() {
        String values = """
                {"chest_circumference":"18","axilla_circumference":"24",
                 "ppe-measurement-non-sterile-gloves":true}
                """;
        assertThatThrownBy(() -> service.validateValues(values, ul01Step()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("щонайменше 3");
    }

    @Test
    void ul01Measurement_sideAndExtrasDoNotCountTowardsThreshold() {
        String values = """
                {"chest_circumference":"18","axilla_circumference":"24",
                 "ppe-measurement-non-sterile-gloves":true,
                 "amputation_side":"R",
                 "contralateral_forearm_length_mm":"250",
                 "contralateral_palm_circumference_mm":"210",
                 "epicondyle_cross_section_mm":"95",
                 "above_epicondyle_cross_section_mm":"100"}
                """;
        assertThatThrownBy(() -> service.validateValues(values, ul01Step()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("щонайменше 3");
    }

    @Test
    void ul01Measurement_everyAllowedSidePasses() {
        for (String side : List.of("R", "L", "BILATERAL")) {
            String values = ul01Values(",\"amputation_side\":\"" + side + "\"");
            assertThatCode(() -> service.validateValues(values, ul01Step()))
                    .as("side %s", side)
                    .doesNotThrowAnyException();
        }
    }

    @Test
    void ul01Measurement_unknownSideFails() {
        String values = ul01Values(",\"amputation_side\":\"INVALID\"");
        assertThatThrownBy(() -> service.validateValues(values, ul01Step()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("сторони ампутації");
    }

    @Test
    void sideBooleanFails() {
        String values = ul02Values(",\"amputation_side\":true");
        assertThatThrownBy(() -> service.validateValues(values, ul02Step()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("сторони ампутації");
    }

    @Test
    void bilateralFlagAcceptsBooleanAndRejectsText() {
        assertThatCode(() -> service.validateValues(ul02Values(",\"bilateral\":true"), ul02Step()))
                .doesNotThrowAnyException();
        assertThatCode(() -> service.validateValues(ul02Values(",\"bilateral\":false"), ul02Step()))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> service.validateValues(ul02Values(",\"bilateral\":\"yes\""), ul02Step()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Білатеральний");
    }

    @Test
    void ul02Measurement_absentSideAndExtrasPass() {
        assertThatCode(() -> service.validateValues(ul02BasePayload(""), ul02Step()))
                .doesNotThrowAnyException();
    }

    @Test
    void ul02Measurement_blankSideAndExtrasPass() {
        String values = ul02BasePayload("""
                ,"amputation_side":"   ",
                 "contralateral_forearm_length_mm":"",
                 "contralateral_palm_circumference_mm":"   ",
                 "epicondyle_cross_section_mm":"",
                 "above_epicondyle_cross_section_mm":""
                """);
        assertThatCode(() -> service.validateValues(values, ul02Step()))
                .doesNotThrowAnyException();
    }

    @Test
    void ul02Measurement_sideAndExtrasDoNotCountTowardsThreshold() {
        String values = """
                {"chest_circumference":"18","axilla_circumference":"24",
                 "amputation_side":"L",
                 "contralateral_forearm_length_mm":"250",
                 "contralateral_palm_circumference_mm":"210",
                 "epicondyle_cross_section_mm":"95",
                 "above_epicondyle_cross_section_mm":"100"}
                """;
        assertThatThrownBy(() -> service.validateValues(values, ul02Step()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("щонайменше 3");
    }

    @Test
    void ul02Measurement_numericExtrasAndCommaDecimalPass() {
        String values = ul02BasePayload("""
                ,"contralateral_forearm_length_mm":"250,5",
                 "contralateral_palm_circumference_mm":"210",
                 "epicondyle_cross_section_mm":"95",
                 "above_epicondyle_cross_section_mm":"100.5"
                """);
        assertThatCode(() -> service.validateValues(values, ul02Step()))
                .doesNotThrowAnyException();
    }

    @Test
    void ul02Measurement_nonNumericExtraFails() {
        String values = ul02BasePayload(",\"contralateral_forearm_length_mm\":\"abc\"");
        assertThatThrownBy(() -> service.validateValues(values, ul02Step()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("числовими");
    }

    @Test
    void extraBooleanFails() {
        String values = ul02BasePayload(",\"epicondyle_cross_section_mm\":true");
        assertThatThrownBy(() -> service.validateValues(values, ul02Step()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("числовими");
    }

    @Test
    void ul02Measurement_legacyPayloadWithoutNewKeysPasses() {
        String values = """
                {"chest_circumference":"18","axilla_circumference":"24","forearm_circumference":"20"}
                """;
        assertThatCode(() -> service.validateValues(values, ul02Step()))
                .doesNotThrowAnyException();
    }
}