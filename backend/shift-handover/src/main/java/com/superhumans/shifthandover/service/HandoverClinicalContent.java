package com.superhumans.shifthandover.service;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Bounded manual clinical text; does not create or alter primary prescriptions. */
public final class HandoverClinicalContent {
    public static final Set<String> FIELDS = Set.of("state", "changes", "results", "actions",
            "unresolved", "monitoring", "next", "escalation", "attention", "unscheduled",
            "consultations", "procedures", "evacuation", "reconstruction", "tasks");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private HandoverClinicalContent() {}

    public static String encode(Map<String, String> fields) {
        if (fields == null || fields.keySet().stream().anyMatch(key -> key == null || !FIELDS.contains(key))
                || fields.values().stream().anyMatch(value -> value == null || value.length() > 2000)) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Невідомі або завеликі поля картки.");
        }
        String encoded = JSON.writeValueAsString(new TreeMap<>(fields));
        if (encoded.length() > 50000) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Вміст картки перевищує допустимий розмір.");
        }
        return encoded;
    }

    public static Map<String, String> decode(String value) {
        return JSON.readValue(value, new TypeReference<TreeMap<String, String>>() {});
    }

    public static void requireComplete(String content) {
        var fields = decode(content);
        var missing = FIELDS.stream().filter(key -> fields.get(key) == null || fields.get(key).isBlank()).sorted().toList();
        if (!missing.isEmpty()) {
            throw new HandoverFailure(422, "HANDOVER_CARD_INCOMPLETE", "Заповніть поля картки: " + String.join(", ", missing));
        }
    }
}
