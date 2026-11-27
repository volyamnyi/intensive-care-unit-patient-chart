package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class HandoverClinicalContentTest {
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
}
