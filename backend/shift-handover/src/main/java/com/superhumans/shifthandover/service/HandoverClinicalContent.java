package com.superhumans.shifthandover.service;

import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Bounded manual clinical text; does not create or alter primary prescriptions. */
public final class HandoverClinicalContent {
    public static final Set<String> FIELDS = Set.of("state", "changes", "results", "actions",
            "unresolved", "monitoring", "next", "escalation", "attention", "unscheduled",
            "consultations", "procedures", "evacuation", "reconstruction", "tasks");
    public static final Set<String> BASE = Set.of("state", "changes", "results", "actions",
            "unresolved", "monitoring", "next", "escalation");
    public static final Set<String> CONDITIONAL = Set.of("attention", "unscheduled",
            "consultations", "procedures", "evacuation", "reconstruction", "tasks");
    public static final Set<String> EVACUATION_FIELDS = Set.of("evacuationPlanStatus", "evacuationDate",
            "evacuationEtaStatus", "evacuationEta", "evacuationPreparation", "evacuationEscort",
            "evacuationUnresolved", "evacuationResponsible");
    public static final Set<String> RECONSTRUCTION_FIELDS = Set.of("reconstructionFlap",
            "reconstructionLocation", "reconstructionBorders", "reconstructionMonitoringMethod",
            "reconstructionMonitoringSigns", "reconstructionLastResult", "reconstructionLastResultAt",
            "reconstructionShiftChanges", "reconstructionFrequency", "reconstructionOrders",
            "reconstructionJointReviewStatus", "reconstructionJointReviewAt",
            "reconstructionJointReviewParticipants", "reconstructionJointReviewResult",
            "reconstructionJointReviewReason");
    private static final String APPLICABILITY_SUFFIX = "Applicability";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private HandoverClinicalContent() {}

    public static String encode(Map<String, String> fields) {
        if (fields == null || fields.keySet().stream().anyMatch(key -> key == null
                    || !FIELDS.contains(key) && !isApplicability(key)
                    && !EVACUATION_FIELDS.contains(key) && !RECONSTRUCTION_FIELDS.contains(key))
                || fields.values().stream().anyMatch(value -> value == null || value.length() > 2000)) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Невідомі або завеликі поля картки.");
        }
        if (fields.entrySet().stream().anyMatch(entry -> isApplicability(entry.getKey())
                && !Set.of("APPLICABLE", "NOT_APPLICABLE", "UNKNOWN").contains(entry.getValue()))) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректний стан застосовності розділу.");
        }
        if (fields.containsKey("evacuationPlanStatus")
                && !Set.of("PLANNED", "AGREED", "UNKNOWN").contains(fields.get("evacuationPlanStatus"))
                || fields.containsKey("evacuationEtaStatus")
                && !Set.of("KNOWN", "UNKNOWN").contains(fields.get("evacuationEtaStatus"))) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректний стан евакуації.");
        }
        if (fields.containsKey("evacuationDate") && !blank(fields.get("evacuationDate"))) {
            try {
                LocalDate.parse(fields.get("evacuationDate"));
            } catch (DateTimeParseException invalid) {
                throw new HandoverFailure(400, "VALIDATION_ERROR", "Дата евакуації має формат yyyy-MM-dd.");
            }
        }
        if (fields.containsKey("reconstructionJointReviewStatus")
                && !Set.of("PERFORMED", "NOT_PERFORMED")
                        .contains(fields.get("reconstructionJointReviewStatus"))) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректний стан спільного огляду.");
        }
        for (String key : List.of("reconstructionLastResultAt", "reconstructionJointReviewAt")) {
            if (!blank(fields.get(key))) {
                try {
                    LocalDateTime.parse(fields.get(key));
                } catch (DateTimeParseException invalid) {
                    throw new HandoverFailure(400, "VALIDATION_ERROR", "Час має формат yyyy-MM-dd'T'HH:mm:ss.");
                }
            }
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
        var missing = Stream.concat(BASE.stream().filter(key -> blank(fields.get(key))),
                CONDITIONAL.stream().filter(key -> {
                    String applicability = fields.get(key + APPLICABILITY_SUFFIX);
                    return "UNKNOWN".equals(applicability) || applicability == null && blank(fields.get(key))
                            || "APPLICABLE".equals(applicability) && blank(fields.get(key))
                            || "NOT_APPLICABLE".equals(applicability) && !blank(fields.get(key));
                })).toList();
        var missingAll = new java.util.ArrayList<>(missing);
        if ("APPLICABLE".equals(fields.get("evacuationApplicability"))) {
            for (String key : EVACUATION_FIELDS) {
                if ("evacuationEta".equals(key) && "UNKNOWN".equals(fields.get("evacuationEtaStatus"))) {
                    if (!blank(fields.get(key))) {
                        missingAll.add(key);
                    }
                } else if (blank(fields.get(key)) || "evacuationPlanStatus".equals(key)
                        && "UNKNOWN".equals(fields.get(key))) {
                    missingAll.add(key);
                }
            }
        } else if (EVACUATION_FIELDS.stream().anyMatch(key -> !blank(fields.get(key)))) {
            missingAll.add("evacuationApplicability");
        }
        if ("APPLICABLE".equals(fields.get("reconstructionApplicability"))) {
            for (String key : RECONSTRUCTION_FIELDS) {
                boolean required = !"reconstructionJointReviewAt".equals(key)
                        && !"reconstructionJointReviewParticipants".equals(key)
                        && !"reconstructionJointReviewResult".equals(key)
                        && !"reconstructionJointReviewReason".equals(key)
                        || "PERFORMED".equals(fields.get("reconstructionJointReviewStatus"))
                        && Set.of("reconstructionJointReviewAt", "reconstructionJointReviewParticipants",
                                "reconstructionJointReviewResult").contains(key)
                        || "NOT_PERFORMED".equals(fields.get("reconstructionJointReviewStatus"))
                        && "reconstructionJointReviewReason".equals(key);
                if (required && blank(fields.get(key))) {
                    missingAll.add(key);
                }
            }
            if ("NOT_PERFORMED".equals(fields.get("reconstructionJointReviewStatus"))) {
                for (String key : List.of("reconstructionJointReviewAt", "reconstructionJointReviewParticipants",
                        "reconstructionJointReviewResult")) {
                    if (!blank(fields.get(key))) {
                        missingAll.add(key);
                    }
                }
            } else if ("PERFORMED".equals(fields.get("reconstructionJointReviewStatus"))
                    && !blank(fields.get("reconstructionJointReviewReason"))) {
                missingAll.add("reconstructionJointReviewReason");
            }
        } else if (RECONSTRUCTION_FIELDS.stream().anyMatch(key -> !blank(fields.get(key)))) {
            missingAll.add("reconstructionApplicability");
        }
        if (!missingAll.isEmpty()) {
            missingAll.sort(String::compareTo);
            throw new HandoverFailure(422, "HANDOVER_CARD_INCOMPLETE",
                    "Заповніть поля картки: " + String.join(", ", missingAll));
        }
    }

    private static boolean isApplicability(String key) {
        return key.endsWith(APPLICABILITY_SUFFIX)
                && CONDITIONAL.contains(key.substring(0, key.length() - APPLICABILITY_SUFFIX.length()));
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
