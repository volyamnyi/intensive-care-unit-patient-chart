package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.time.LocalDate;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class HandoverClinicalContentTest {
    @Test
    void stablePatientUsesMinimalFieldsAndSpecialAttentionUsesFullChain() {
        var minimal = new java.util.HashMap<String, String>();
        minimal.put("state", "Стабільний стан (синтетичний тест)");
        minimal.put("unresolved", "Немає невирішених питань (синтетичний тест)");
        minimal.put("next", "Продовжити спостереження (синтетичний тест)");
        HandoverClinicalContent.CONDITIONAL.forEach(key -> minimal.put(key + "Applicability", "NOT_APPLICABLE"));
        HandoverClinicalContent.requireComplete(HandoverClinicalContent.encode(minimal));

        minimal.put("attentionApplicability", "APPLICABLE");
        var failure = assertThrows(HandoverFailure.class,
                () -> HandoverClinicalContent.requireComplete(HandoverClinicalContent.encode(minimal)));
        assertTrue(failure.getMessage().contains("changes"));
        assertTrue(failure.getMessage().contains("monitoring"));
    }

    @Test
    void reconstructionMemoFrequencyAndPerfusionEscalationAreEnforced() {
        var fields = new java.util.HashMap<String, String>();
        HandoverClinicalContent.BASE.forEach(key -> fields.put(key, "Перевірено (синтетичний тест)"));
        HandoverClinicalContent.CONDITIONAL.forEach(key -> fields.put(key + "Applicability", "NOT_APPLICABLE"));
        fields.put("reconstructionApplicability", "APPLICABLE");
        fields.put("reconstruction", "Реконструктивний пацієнт (синтетичний тест)");
        fields.put("reconstructionSurgeryAt", "2026-11-27T08:00:00");
        fields.put("reconstructionActualFrequency", "EVERY_1_HOUR");
        for (String key : HandoverClinicalContent.RECONSTRUCTION_FIELDS) {
            if (!key.startsWith("reconstructionJointReview")) {
                fields.put(key, "Значення (синтетичний тест)");
            }
        }
        fields.put("reconstructionLastResultAt", "2026-11-28T10:30:00");
        fields.put("reconstructionJointReviewStatus", "NOT_PERFORMED");
        fields.put("reconstructionJointReviewReason", "Очікує огляду (синтетичний тест)");
        var frequency = assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.requireComplete(
                HandoverClinicalContent.encode(fields), null, LocalDate.of(2026, 11, 28)));
        assertTrue(frequency.getMessage().contains("reconstructionDeviationReason"));
        fields.put("reconstructionDeviationReason", "Клінічне рішення (синтетичний тест)");
        fields.put("reconstructionPerfusionSuspicion", "true");
        var escalation = assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.requireComplete(
                HandoverClinicalContent.encode(fields), null, LocalDate.of(2026, 11, 28)));
        assertTrue(escalation.getMessage().contains("reconstructionEscalationRecipient"));
        fields.put("reconstructionEscalationRecipient", "Хірург (синтетичний тест)");
        fields.put("reconstructionEscalationAt", "2026-11-28T10:35:00");
        HandoverClinicalContent.requireComplete(HandoverClinicalContent.encode(fields), null, LocalDate.of(2026, 11, 28));
    }

    @Test
    void structuredSectionsRequireTheirFieldsWhenApplicable() {
        var fields = new java.util.HashMap<String, String>();
        HandoverClinicalContent.BASE.forEach(key -> fields.put(key, "Перевірено (синтетичний тест)"));
        HandoverClinicalContent.CONDITIONAL.forEach(key -> fields.put(key + "Applicability", "NOT_APPLICABLE"));
        fields.put("unscheduledApplicability", "APPLICABLE");
        var missing = assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.requireComplete(
                HandoverClinicalContent.encode(fields)));
        assertTrue(missing.getMessage().contains("unscheduledOrders"));
        fields.put("unscheduledOrders", "[{\"order\":\"Препарат\",\"reason\":\"Причина\",\"prescribedAt\":\"2026-11-28T10:00\",\"followUp\":\"Контроль\",\"owner\":\"Лікар\"}]");
        HandoverClinicalContent.requireComplete(HandoverClinicalContent.encode(fields));
        assertEquals(400, assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.encode(
                Map.of("unscheduledOrders", "[{\"order\":\"Препарат\"}]"))).status());
    }

    @Test
    void canonicalEncodingDoesNotDependOnClientFieldOrder() {
        Map<String, String> first = new LinkedHashMap<>();
        first.put("state", "Синтетичний стан");
        first.put("changes", "Немає");
        Map<String, String> second = new LinkedHashMap<>();
        second.put("changes", "Немає");
        second.put("state", "Синтетичний стан");
        assertEquals(HandoverClinicalContent.encode(first), HandoverClinicalContent.encode(second));
        assertEquals(first, HandoverClinicalContent.decode(HandoverClinicalContent.encode(first)));
    }

    @Test
    void unknownOversizedAndExcessiveEncodedContentAreRejectedBeforeDatabaseWrite() {
        assertEquals(400, assertThrows(HandoverFailure.class,
                () -> HandoverClinicalContent.encode(Map.of("unknown", "value"))).status());
        assertEquals(400, assertThrows(HandoverFailure.class,
                () -> HandoverClinicalContent.encode(Map.of("state", "x".repeat(2001)))).status());
        Map<String, String> escaped = HandoverClinicalContent.FIELDS.stream()
                .collect(Collectors.toMap(key -> key, key -> "\0".repeat(2000)));
        assertEquals(400, assertThrows(HandoverFailure.class,
                () -> HandoverClinicalContent.encode(escaped)).status());
    }

    @Test
    void absentOrBlankSectionsAreNotEquivalentToExplicitNoIssues() {
        assertEquals(422, assertThrows(HandoverFailure.class,
                () -> HandoverClinicalContent.requireComplete("{}")).status());
        var all = HandoverClinicalContent.FIELDS.stream()
                .collect(Collectors.toMap(key -> key, key -> "Не застосовується (тест)."));
        HandoverClinicalContent.requireComplete(HandoverClinicalContent.encode(all));
        all.put("next", " ");
        assertTrue(assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.requireComplete(
                HandoverClinicalContent.encode(all))).getMessage().contains("next"));
    }

    @Test
    void conditionalSectionsNeedExplicitApplicabilityAndCannotHideExistingText() {
        var content = new java.util.HashMap<String, String>();
        HandoverClinicalContent.BASE.forEach(key -> content.put(key, "Перевірено (синтетичний тест)"));
        assertTrue(assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.requireComplete(
                HandoverClinicalContent.encode(content))).getMessage().contains("evacuation"));

        HandoverClinicalContent.CONDITIONAL.forEach(key -> content.put(key + "Applicability", "NOT_APPLICABLE"));
        HandoverClinicalContent.requireComplete(HandoverClinicalContent.encode(content));
        content.put("evacuationApplicability", "UNKNOWN");
        assertTrue(assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.requireComplete(
                HandoverClinicalContent.encode(content))).getMessage().contains("evacuation"));
        content.put("evacuationApplicability", "APPLICABLE");
        assertTrue(assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.requireComplete(
                HandoverClinicalContent.encode(content))).getMessage().contains("evacuation"));
        content.put("evacuation", "Очікує підтвердження (синтетичний тест)");
        assertTrue(assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.requireComplete(
                HandoverClinicalContent.encode(content))).getMessage().contains("evacuationPlanStatus"));
        content.put("evacuationPlanStatus", "PLANNED");
        content.put("evacuationDate", "2026-11-29");
        content.put("evacuationEtaStatus", "UNKNOWN");
        content.put("evacuationPreparation", "Підготовка (синтетичний тест)");
        content.put("evacuationEscort", "Супровід (синтетичний тест)");
        content.put("evacuationUnresolved", "Невирішено (синтетичний тест)");
        content.put("evacuationResponsible", "Лікар (синтетичний тест)");
        HandoverClinicalContent.requireComplete(HandoverClinicalContent.encode(content));
        content.put("evacuationEtaStatus", "KNOWN");
        assertTrue(assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.requireComplete(
                HandoverClinicalContent.encode(content))).getMessage().contains("evacuationEta"));
        content.put("evacuationEta", "10:30 (синтетичний тест)");
        HandoverClinicalContent.requireComplete(HandoverClinicalContent.encode(content));
        content.put("evacuationApplicability", "NOT_APPLICABLE");
        assertTrue(assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.requireComplete(
                HandoverClinicalContent.encode(content))).getMessage().contains("evacuation"));
        content.remove("evacuation");
        content.keySet().removeAll(HandoverClinicalContent.EVACUATION_FIELDS);
        assertEquals(400, assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.encode(
                Map.of("evacuationApplicability", "maybe"))).status());
        assertEquals(400, assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.encode(
                Map.of("evacuationDate", "not-a-date"))).status());
    }

    @Test
    void reconstructionRequiresActualMonitoringAndExplicitJointReviewOutcome() {
        var fields = new java.util.HashMap<String, String>();
        HandoverClinicalContent.BASE.forEach(key -> fields.put(key, "Перевірено (синтетичний тест)"));
        HandoverClinicalContent.CONDITIONAL.forEach(key -> fields.put(key + "Applicability", "NOT_APPLICABLE"));
        fields.put("reconstructionApplicability", "APPLICABLE");
        fields.put("reconstruction", "Реконструктивний пацієнт (синтетичний тест)");
        fields.put("reconstructionSurgeryAt", "2026-11-27T08:00:00");
        fields.put("reconstructionActualFrequency", "EVERY_1_HOUR");
        assertTrue(assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.requireComplete(
                HandoverClinicalContent.encode(fields))).getMessage().contains("reconstructionJointReviewStatus"));
        for (String key : HandoverClinicalContent.RECONSTRUCTION_FIELDS) {
            if (!key.startsWith("reconstructionJointReview")) {
                fields.put(key, "Значення (синтетичний тест)");
            }
        }
        fields.put("reconstructionLastResultAt", "2026-11-28T10:30:00");
        fields.put("reconstructionJointReviewStatus", "NOT_PERFORMED");
        assertTrue(assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.requireComplete(
                HandoverClinicalContent.encode(fields))).getMessage().contains("reconstructionJointReviewReason"));
        fields.put("reconstructionJointReviewReason", "Очікує огляду (синтетичний тест)");
        HandoverClinicalContent.requireComplete(HandoverClinicalContent.encode(fields));
        fields.remove("reconstructionJointReviewReason");
        fields.put("reconstructionJointReviewStatus", "PERFORMED");
        for (String key : List.of("reconstructionJointReviewAt", "reconstructionJointReviewParticipants",
                "reconstructionJointReviewResult")) {
            fields.put(key, "Значення (синтетичний тест)");
        }
        fields.put("reconstructionJointReviewAt", "2026-11-28T11:00:00");
        HandoverClinicalContent.requireComplete(HandoverClinicalContent.encode(fields));
        assertEquals(400, assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.encode(
                Map.of("reconstructionJointReviewStatus", "MAYBE"))).status());
        assertEquals(400, assertThrows(HandoverFailure.class, () -> HandoverClinicalContent.encode(
                Map.of("reconstructionJointReviewAt", "yesterday"))).status());
    }
}
