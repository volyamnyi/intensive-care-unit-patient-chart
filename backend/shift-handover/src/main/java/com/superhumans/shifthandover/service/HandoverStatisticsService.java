package com.superhumans.shifthandover.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Meeting-summary metrics with explicit provenance. A metric without an approved source or
 * rule is reported UNAVAILABLE/RULE_NOT_CONFIGURED, never as a clinical zero. Explicit manual
 * fallback values keep their real author and provenance and are never labelled automatic.
 */
public final class HandoverStatisticsService {
    public static final String MEASURED = "LOCAL_MEASURED";
    public static final String MANUAL_ATTESTED = "MANUAL_ATTESTED";
    public static final String UNAVAILABLE = "UNAVAILABLE";
    public static final String RULE_NOT_CONFIGURED = "RULE_NOT_CONFIGURED";
    public static final String NO_ADAPTER = "NO_APPROVED_SOURCE_ADAPTER";
    public static final String PPR_REGISTRY = "LOCAL_PPR_REGISTRY";
    public static final Set<String> ATTESTABLE = Set.of("NEW_HOSPITALIZATIONS", "DISCHARGES", "ICU_TRANSFERS",
            "ACTIVE_INPATIENT_EPISODES", "ICU_PATIENTS", "TEMPERATURE_OUT_OF_RANGE",
            "BP_OUT_OF_RANGE", "PAIN_OUT_OF_RANGE", "OTHER_ATTENTION");
    private static final Set<String> LEGACY_ATTESTATIONS = Set.of("NEW_HOSPITALIZATIONS", "DISCHARGES",
            "ICU_TRANSFERS", "ACTIVE_INPATIENT_EPISODES");

    public record Metric(String code, String label, Long value, String unit, String status, String source,
            Instant asOf, String note, Long authorId, String provenance) {}
    public record Summary(UUID departmentId, Instant measuredAt, Instant outgoingStart, Instant outgoingEnd,
            List<Metric> metrics) {}
    public record Attestation(UUID requestKey, String metricCode, long value, Instant asOf, String provenance,
            String reason) {}
    public record AttestationView(UUID id, String metricCode, long value, Instant asOf, String provenance,
            String reason, long authorId, String authorRole, Instant recordedAt) {}
    public record CurrentHuddle(UUID handoverId, Summary summary) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final java.time.Clock clock;

    public HandoverStatisticsService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx,
            java.time.Clock clock) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
    }

    /** Current huddle for a department; nurses can read and attest without accessing clinical handover content. */
    public CurrentHuddle current(HandoverService.Actor actor, UUID departmentId) {
        core.huddleDepartmentAccess(actor, departmentId);
        var ids = jdbc.query("SELECT id FROM handovers WHERE department_id = ? "
                        + "ORDER BY incoming_date DESC, created_at DESC, id LIMIT 1",
                (rs, index) -> rs.getObject(1, UUID.class), departmentId);
        if (ids.isEmpty()) {
            throw new HandoverFailure(404, "NOT_FOUND", "Поточної передачі для відділення немає.");
        }
        UUID handoverId = ids.getFirst();
        return new CurrentHuddle(handoverId, summary(actor, handoverId));
    }

    public Summary summary(HandoverService.Actor actor, UUID handoverId) {
        return tx.execute(status -> {
            var row = core.row(handoverId, false);
            core.huddleAccess(actor, row);
            Instant measuredAt = clock.instant();
            var outgoing = new com.superhumans.shifthandover.domain.DailyShift(row.date()).previous();
            Long ppr = jdbc.queryForObject("SELECT COUNT(*) FROM patient_ppr_state "
                    + "WHERE department_id = ? AND active = TRUE", Long.class, row.department());
            return new Summary(row.department(), measuredAt, outgoing.start(), outgoing.end(),
                    List.of(new Metric("PPR_ACTIVE_EPISODES", "Пацієнти ППР", ppr, "patients", MEASURED,
                                    PPR_REGISTRY, measuredAt,
                                    "Унікальні пацієнти з активною ознакою ППР у цьому відділенні; це не кількість карток і не "
                                            + "клінічне охоплення.", null, null),
                            attestedOrUnavailable(handoverId, "NEW_HOSPITALIZATIONS", "Нові госпіталізації", "events",
                                    "Джерело госпіталізацій за вихідний інтервал не підключене."),
                            attestedOrUnavailable(handoverId, "DISCHARGES", "Виписки", "events",
                                    "Джерело виписок за вихідний інтервал не підключене."),
                            attestedOrUnavailable(handoverId, "ICU_TRANSFERS", "Переведення у ВАІТ", "events",
                                    "Джерело переведень за вихідний інтервал не підключене."),
                            attestedOrUnavailable(handoverId, "ACTIVE_INPATIENT_EPISODES", "Загальна кількість пацієнтів",
                                    "episodes", "Джерело активних стаціонарних епізодів не підключене."),
                            attestedOrUnavailable(handoverId, "ICU_PATIENTS", "Пацієнти в ПІТ", "patients",
                                    "Ручний показник наради; автоматичне джерело не підключене."),
                            attestedOrUnavailable(handoverId, "TEMPERATURE_OUT_OF_RANGE",
                                    "Температура поза межами", "patients",
                                    "Ручний показник наради; автоматичне джерело не підключене."),
                            attestedOrUnavailable(handoverId, "BP_OUT_OF_RANGE",
                                    "Артеріальний тиск поза межами", "patients",
                                    "Ручний показник наради; автоматичне джерело не підключене."),
                            attestedOrUnavailable(handoverId, "PAIN_OUT_OF_RANGE",
                                    "Біль поза межами", "patients",
                                    "Ручний показник наради; автоматичне джерело не підключене."),
                            attestedOrUnavailable(handoverId, "OTHER_ATTENTION", "Інші ситуації уваги", "patients",
                                    "Ручний показник наради; структуроване джерело не підключене.")));
        });
    }

    /** Manual fallback is an explicit decision with a real author; it is never labelled automatic. */
    public AttestationView attest(HandoverService.Actor actor, UUID handoverId, Attestation input) {
        validate(input);
        return tx.execute(status -> {
            var row = core.row(handoverId, true);
            core.huddleAccess(actor, row);
            if (!("ADMINISTRATOR".equals(actor.role())
                    || "HEAD_OF_DEPARTMENT".equals(actor.role())
                    || Set.of("DOCTOR", "NURSE").contains(actor.role())
                    && (core.member(actor.id(), row.department(), false)
                            || core.assigned(actor.id(), row.department())))) {
                throw new HandoverFailure(403, "FORBIDDEN",
                        "Ручне значення статистики фіксує член відділення; технічний адміністратор без доступу не може.");
            }
            var replay = jdbc.query("SELECT id, metric_code, metric_value, attested_for, provenance, reason, author_id, author_role, "
                            + "recorded_at FROM " + tableFor(input.metricCode()) + " WHERE handover_id = ? AND author_id = ? "
                            + "AND request_key = ? ORDER BY " + orderBy(input.metricCode()),
                    (rs, index) -> view(rs), handoverId, actor.id(), input.requestKey());
            if (!replay.isEmpty()) {
                var previous = replay.getFirst();
                if (!previous.metricCode().equals(input.metricCode().trim()) || previous.value() != input.value()
                        || !Objects.equals(previous.asOf(), input.asOf())
                        || !previous.provenance().equals(input.provenance().trim())
                        || !previous.reason().equals(input.reason().trim())) {
                    throw new HandoverFailure(409, "IDEMPOTENCY_CONFLICT", "Ключ ручного значення вже використано.");
                }
                return previous;
            }
            UUID id = UUID.randomUUID();
            Instant recorded = clock.instant();
            jdbc.update("INSERT INTO " + tableFor(input.metricCode())
                            + " (id, handover_id, department_id, metric_code, metric_value, "
                            + "attested_for, provenance, reason, author_id, author_role, request_key, recorded_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", id, handoverId, row.department(),
                    input.metricCode().trim(), input.value(), Timestamp.from(input.asOf()),
                    input.provenance().trim(), input.reason().trim(), actor.id(), actor.role(), input.requestKey(),
                    Timestamp.from(recorded));
            return new AttestationView(id, input.metricCode().trim(), input.value(), input.asOf(),
                    input.provenance().trim(), input.reason().trim(), actor.id(), actor.role(), recorded);
        });
    }

    private Metric attestedOrUnavailable(UUID handoverId, String code, String label, String unit, String missingNote) {
        var rows = jdbc.query("SELECT metric_value, attested_for, provenance, author_id FROM "
                        + tableFor(code) + " WHERE handover_id = ? AND metric_code = ? "
                        + "ORDER BY " + orderBy(code) + " LIMIT 1",
                (rs, index) -> new Object[] {rs.getLong(1), rs.getTimestamp(2).toInstant(),
                        rs.getString(3), rs.getLong(4)}, handoverId, code);
        if (rows.isEmpty()) {
            return new Metric(code, label, null, unit, UNAVAILABLE, NO_ADAPTER, clock.instant(), missingNote, null, null);
        }
        Object[] value = rows.getFirst();
        return new Metric(code, label, (Long) value[0], unit, MANUAL_ATTESTED, MANUAL_ATTESTED,
                (Instant) value[1], "Ручне резервне значення з автором і походженням; не автоматичне джерело.",
                (Long) value[3], (String) value[2]);
    }

    private static String tableFor(String metricCode) {
        return LEGACY_ATTESTATIONS.contains(metricCode == null ? "" : metricCode.trim())
                ? "handover_statistic_attestations" : "handover_huddle_attestations";
    }

    private static String orderBy(String metricCode) {
        return LEGACY_ATTESTATIONS.contains(metricCode == null ? "" : metricCode.trim())
                ? "recorded_at DESC, attestation_seq DESC" : "recorded_at DESC, id DESC";
    }

    private AttestationView view(java.sql.ResultSet rs) {
        try {
            return new AttestationView(rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3),
                    rs.getTimestamp(4).toInstant(), rs.getString(5), rs.getString(6), rs.getLong(7),
                    rs.getString(8), rs.getTimestamp(9).toInstant());
        } catch (java.sql.SQLException error) {
            throw new IllegalStateException("Unable to read statistic attestation", error);
        }
    }

    private static void validate(Attestation input) {
        if (input == null || input.requestKey() == null || input.metricCode() == null
                || !ATTESTABLE.contains(input.metricCode().trim()) || input.value() < 0 || input.asOf() == null
                || input.provenance() == null || input.provenance().isBlank() || input.provenance().length() > 1000
                || input.reason() == null || input.reason().isBlank() || input.reason().length() > 1000) {
            throw new HandoverFailure(400, "VALIDATION_ERROR",
                    "Потрібні ключ, підтримуваний показник, невід'ємне значення, час, походження та причина.");
        }
    }
}