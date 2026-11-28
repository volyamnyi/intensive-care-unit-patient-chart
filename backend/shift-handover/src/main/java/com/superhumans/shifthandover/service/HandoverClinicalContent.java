package com.superhumans.shifthandover.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Bounded manual clinical text; does not create or alter primary prescriptions.
 *
 * <p>The full memo is supported: a stable patient needs only the minimal handover
 * fields, while a special-attention patient must provide the complete chain. The
 * structured sections (unscheduled orders, consultations, procedures) are stored as
 * validated JSON arrays inside the immutable revision snapshot.</p>
 */
public final class HandoverClinicalContent {
    public static final Set<String> FIELDS = Set.of("state", "changes", "results", "actions",
            "unresolved", "monitoring", "next", "escalation", "attention", "unscheduled",
            "consultations", "procedures", "evacuation", "reconstruction", "tasks");
    public static final Set<String> BASE = Set.of("state", "changes", "results", "actions",
            "unresolved", "monitoring", "next", "escalation");
    public static final Set<String> MINIMAL = Set.of("state", "unresolved", "next");
    public static final Set<String> CONDITIONAL = Set.of("attention", "unscheduled",
            "consultations", "procedures", "evacuation", "reconstruction", "tasks");
    public static final Set<String> STRUCTURED = Set.of("unscheduledOrders", "consultationRecords", "procedureRecords");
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
    public static final Set<String> RECONSTRUCTION_EXTRA = Set.of("reconstructionSurgeryAt",
            "reconstructionActualFrequency", "reconstructionDeviationReason",
            "reconstructionPerfusionSuspicion", "reconstructionEscalationRecipient",
            "reconstructionEscalationAt");

    private static final String APPLICABILITY_SUFFIX = "Applicability";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> FREQUENCIES = Set.of("EVERY_1_HOUR", "EVERY_2_HOURS",
            "EVERY_4_HOURS", "OTHER");

    private HandoverClinicalContent() {}

    public static String encode(Map<String, String> fields) {
        if (fields == null || fields.keySet().stream().anyMatch(key -> key == null
                    || !FIELDS.contains(key) && !STRUCTURED.contains(key) && !isApplicability(key)
                    && !EVACUATION_FIELDS.contains(key) && !RECONSTRUCTION_FIELDS.contains(key)
                    && !RECONSTRUCTION_EXTRA.contains(key))
                || fields.entrySet().stream().anyMatch(entry -> entry.getValue() == null
                    || (STRUCTURED.contains(entry.getKey()) ? entry.getValue().length() > 20000
                        : entry.getValue().length() > 2000))) {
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
        if (fields.containsKey("reconstructionActualFrequency")
                && !FREQUENCIES.contains(fields.get("reconstructionActualFrequency"))) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректна фактична частота моніторингу.");
        }
        if (fields.containsKey("reconstructionPerfusionSuspicion")
                && !Set.of("true", "false").contains(fields.get("reconstructionPerfusionSuspicion"))) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректна ознака підозри порушення перфузії.");
        }
        for (String key : List.of("reconstructionLastResultAt", "reconstructionJointReviewAt",
                "reconstructionSurgeryAt", "reconstructionEscalationAt")) {
            if (!blank(fields.get(key))) {
                parseDateTime(fields.get(key), "Час має формат yyyy-MM-dd'T'HH:mm[:ss].");
            }
        }
        for (String key : STRUCTURED) {
            if (fields.containsKey(key) && !blank(fields.get(key))) {
                validateStructured(key, fields.get(key));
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

    public static List<Map<String, Object>> decodeList(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return JSON.readValue(value, new TypeReference<List<Map<String, Object>>>() {});
    }

    public static void requireComplete(String content) {
        requireComplete(content, null, null);
    }

    /**
     * Full-memo completeness. A stable patient needs only the minimal fields; a PPR /
     * special-attention patient needs the complete clinical chain. Conditional sections
     * are required only when explicitly applicable.
     */
    public static void requireComplete(String content, String inclusionReason, LocalDate handoverDate) {
        var fields = decode(content);
        boolean special = "PPR".equalsIgnoreCase(inclusionReason == null ? "" : inclusionReason.trim())
                || "APPLICABLE".equals(fields.get("attentionApplicability"));
        Set<String> requiredBase = special ? BASE : MINIMAL;

        var missingAll = new ArrayList<String>();
        requiredBase.stream().filter(key -> blank(fields.get(key))).forEach(missingAll::add);

        for (String key : CONDITIONAL) {
            String applicability = fields.get(key + APPLICABILITY_SUFFIX);
            String structured = structuredKey(key);
            if ("UNKNOWN".equals(applicability) || applicability == null
                    && (structured == null ? blank(fields.get(key))
                        : blank(fields.get(structured)) && blank(fields.get(key)))) {
                missingAll.add(key);
            } else if ("APPLICABLE".equals(applicability)) {
                if (structured == null) {
                    if (blank(fields.get(key))) {
                        missingAll.add(key);
                    }
                } else if (blank(fields.get(structured))) {
                    missingAll.add(structured);
                }
            } else if ("NOT_APPLICABLE".equals(applicability)
                    && (!blank(fields.get(key)) || structured != null && !blank(fields.get(structured)))) {
                missingAll.add(key);
            }
        }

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
            requireReconstructionMemoFields(fields, handoverDate, missingAll);
        } else if (RECONSTRUCTION_FIELDS.stream().anyMatch(key -> !blank(fields.get(key)))
                || RECONSTRUCTION_EXTRA.stream().anyMatch(key -> !blank(fields.get(key)))) {
            missingAll.add("reconstructionApplicability");
        }

        if (!missingAll.isEmpty()) {
            missingAll.sort(String::compareTo);
            throw new HandoverFailure(422, "HANDOVER_CARD_INCOMPLETE",
                    "Заповніть поля картки: " + String.join(", ", missingAll));
        }
    }

    private static void requireReconstructionMemoFields(Map<String, String> fields, LocalDate handoverDate,
            List<String> missing) {
        if (blank(fields.get("reconstructionSurgeryAt"))) {
            missing.add("reconstructionSurgeryAt");
        }
        if (blank(fields.get("reconstructionActualFrequency"))) {
            missing.add("reconstructionActualFrequency");
        }
        if (!blank(fields.get("reconstructionSurgeryAt")) && handoverDate != null) {
            LocalDate surgeryDate = parseDate(fields.get("reconstructionSurgeryAt"),
                    "Дата операції має формат yyyy-MM-dd'T'HH:mm[:ss].");
            String normative = normativeFrequency(surgeryDate, handoverDate);
            String actual = fields.get("reconstructionActualFrequency");
            if (normative != null && !normative.equals(actual) && blank(fields.get("reconstructionDeviationReason"))) {
                missing.add("reconstructionDeviationReason");
            }
            if (actual != null && "OTHER".equals(actual) && blank(fields.get("reconstructionDeviationReason"))) {
                missing.add("reconstructionDeviationReason");
            }
        }
        if ("true".equals(fields.get("reconstructionPerfusionSuspicion"))) {
            if (blank(fields.get("reconstructionEscalationRecipient"))) {
                missing.add("reconstructionEscalationRecipient");
            }
            if (blank(fields.get("reconstructionEscalationAt"))) {
                missing.add("reconstructionEscalationAt");
            }
        }
    }

    /** 1st day hourly, 2nd every 2 hours, 3rd every 4 hours; after that D-08. */
    public static String normativeFrequency(LocalDate surgeryDate, LocalDate handoverDate) {
        long day = ChronoUnit.DAYS.between(surgeryDate, handoverDate) + 1;
        return switch ((int) day) {
            case 1 -> "EVERY_1_HOUR";
            case 2 -> "EVERY_2_HOURS";
            case 3 -> "EVERY_4_HOURS";
            default -> null;
        };
    }

    private static String structuredKey(String conditionalKey) {
        return switch (conditionalKey) {
            case "unscheduled" -> "unscheduledOrders";
            case "consultations" -> "consultationRecords";
            case "procedures" -> "procedureRecords";
            default -> null;
        };
    }

    private static void validateStructured(String key, String value) {
        List<Map<String, Object>> rows;
        try {
            rows = JSON.readValue(value, new TypeReference<List<Map<String, Object>>>() {});
        } catch (RuntimeException invalid) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректний структурований розділ картки.");
        }
        if (rows.size() > 50) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Забагато рядків у структурованому розділі.");
        }
        for (Map<String, Object> row : rows) {
            switch (key) {
                case "unscheduledOrders" -> requireFields(row, "order", "reason", "prescribedAt",
                        "followUp", "owner");
                case "consultationRecords" -> {
                    requireFields(row, "urgency", "requestedAt", "nextAction", "responsible");
                    if (!Set.of("URGENT", "PLANNED").contains(text(row.get("urgency")))) {
                        throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректна ургентність консультації.");
                    }
                    if (!blank(text(row.get("performedAt")))) {
                        requireFields(row, "result");
                    }
                    if ("PENDING".equals(text(row.get("resultStatus")))) {
                        requireFields(row, "resultReviewer");
                    }
                }
                case "procedureRecords" -> {
                    if (!Set.of("DRESSING", "PROCEDURE", "WOUND_REVIEW").contains(text(row.get("type")))) {
                        throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректний тип процедури.");
                    }
                    if (blank(text(row.get("performedAt")))) {
                        requireFields(row, "plannedAt", "condition", "responsible");
                    } else {
                        requireFields(row, "result");
                        if (blank(text(row.get("nextReviewAt"))) && blank(text(row.get("nextReviewCondition")))) {
                            throw new HandoverFailure(400, "VALIDATION_ERROR",
                                    "Вкажіть наступний огляд або умову контролю процедури.");
                        }
                    }
                }
                default -> throw new HandoverFailure(400, "VALIDATION_ERROR", "Невідомий структурований розділ.");
            }
        }
    }

    private static void requireFields(Map<String, Object> row, String... fields) {
        for (String field : fields) {
            if (blank(text(row.get(field)))) {
                throw new HandoverFailure(400, "VALIDATION_ERROR",
                        "У структурованому розділі відсутнє поле: " + field + ".");
            }
        }
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static void parseDateTime(String value, String message) {
        try {
            if (value.length() == 10) {
                LocalDate.parse(value);
            } else {
                LocalDateTime.parse(value);
            }
        } catch (DateTimeParseException invalid) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", message);
        }
    }

    private static LocalDate parseDate(String value, String message) {
        try {
            return value.length() == 10 ? LocalDate.parse(value) : LocalDateTime.parse(value).toLocalDate();
        } catch (DateTimeParseException invalid) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", message);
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