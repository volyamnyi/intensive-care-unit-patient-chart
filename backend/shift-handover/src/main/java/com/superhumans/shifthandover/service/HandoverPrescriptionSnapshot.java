package com.superhumans.shifthandover.service;

import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import java.util.List;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Immutable JSON snapshot of the prescription items frozen with the handover revision. */
public final class HandoverPrescriptionSnapshot {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private HandoverPrescriptionSnapshot() {}

    public static String encode(List<HandoverPrescriptionDirectory.Item> items) {
        return JSON.writeValueAsString(items == null ? List.of() : items);
    }

    public static List<HandoverPrescriptionDirectory.Item> decode(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return JSON.readValue(value, new TypeReference<List<HandoverPrescriptionDirectory.Item>>() {});
    }
}