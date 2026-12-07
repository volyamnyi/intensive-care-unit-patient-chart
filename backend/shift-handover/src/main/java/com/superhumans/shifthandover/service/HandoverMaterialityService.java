package com.superhumans.shifthandover.service;

import com.superhumans.audit.AuditEvent;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicit clinical-owner policy. An absent rule never means clinically material or immaterial. */
public final class HandoverMaterialityService {
    public static final String RULE_NOT_CONFIGURED = "RULE_NOT_CONFIGURED";
    public record Rule(String source, String eventType, UUID departmentId, boolean material,
            long approvedBy, String approvalReference, java.time.Instant recordedAt) {}
    public record Decision(UUID requestKey, String source, String eventType, UUID departmentId,
            boolean material, String approvalReference) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final HandoverAudit audit;

    public HandoverMaterialityService(HandoverService core, JdbcTemplate jdbc,
            TransactionTemplate tx, Clock clock, HandoverAudit audit) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.audit = audit;
    }

    public Rule configure(HandoverService.Actor actor, Decision input) {
        validate(input);
        return tx.execute(status -> {
            if (!"ADMINISTRATOR".equals(actor.role())) {
                throw new HandoverFailure(403, "FORBIDDEN", "Потрібна роль адміністратора для реєстрації рішення.");
            }
            var replay = jdbc.query("SELECT source, event_type, department_id, material, actor_id, approval_reference, recorded_at "
                            + "FROM handover_source_materiality_decisions WHERE actor_id = ? AND request_key = ?",
                    (rs, index) -> new Rule(rs.getString(1), rs.getString(2), rs.getObject(3, UUID.class),
                            rs.getBoolean(4), rs.getLong(5), rs.getString(6), rs.getTimestamp(7).toInstant()),
                    actor.id(), input.requestKey());
            if (!replay.isEmpty()) {
                var previous = replay.getFirst();
                if (!same(previous, input)) {
                    throw new HandoverFailure(409, "IDEMPOTENCY_CONFLICT", "Ключ рішення вже використано.");
                }
                return previous;
            }
            var now = clock.instant();
            UUID decisionId = UUID.randomUUID();
            jdbc.update("INSERT INTO handover_source_materiality_decisions "
                            + "(id, source, event_type, department_id, material, actor_id, approval_reference, request_key, recorded_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", decisionId, input.source().trim(),
                    input.eventType().trim(), input.departmentId(), input.material(), actor.id(),
                    input.approvalReference().trim(), input.requestKey(), Timestamp.from(now));
            int updated = jdbc.update("UPDATE handover_source_materiality_rules SET material = ?, approved_by = ?, "
                            + "approval_reference = ?, recorded_at = ? WHERE source = ? AND event_type = ? AND department_id = ?",
                    input.material(), actor.id(), input.approvalReference().trim(), Timestamp.from(now),
                    input.source().trim(), input.eventType().trim(), input.departmentId());
            if (updated == 0) {
                jdbc.update("INSERT INTO handover_source_materiality_rules "
                                + "(source, event_type, department_id, material, approved_by, approval_reference, recorded_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?)", input.source().trim(), input.eventType().trim(),
                        input.departmentId(), input.material(), actor.id(), input.approvalReference().trim(), Timestamp.from(now));
            }
            audit.append("handover.materiality.configure", actor,
                    new AuditEvent.AuditTarget("MaterialityRule", input.departmentId().toString(),
                            input.source().trim() + "/" + input.eventType().trim()),
                    List.of(new AuditEvent.AuditTarget("MaterialityDecision", decisionId.toString(), null)));
            return stored(input.source().trim(), input.eventType().trim(), input.departmentId());
        });
    }

    /** Replay and first response must both reflect the value actually persisted, including timestamp precision. */
    private Rule stored(String source, String eventType, UUID departmentId) {
        return jdbc.queryForObject("SELECT source, event_type, department_id, material, approved_by, "
                        + "approval_reference, recorded_at FROM handover_source_materiality_rules "
                        + "WHERE source = ? AND event_type = ? AND department_id = ?",
                (rs, index) -> new Rule(rs.getString(1), rs.getString(2), rs.getObject(3, UUID.class),
                        rs.getBoolean(4), rs.getLong(5), rs.getString(6), rs.getTimestamp(7).toInstant()),
                source, eventType, departmentId);
    }

    public List<Rule> list(HandoverService.Actor actor, UUID departmentId) {
        return tx.execute(status -> {
            if (departmentId == null || !"ADMINISTRATOR".equals(actor.role())
                    && !core.departmentAccess(actor, departmentId)) {
                throw new HandoverFailure(404, "NOT_FOUND", "Відділення не знайдено.");
            }
            return jdbc.query("SELECT source, event_type, department_id, material, approved_by, approval_reference, recorded_at "
                            + "FROM handover_source_materiality_rules WHERE department_id = ? ORDER BY source, event_type",
                    (rs, index) -> new Rule(rs.getString(1), rs.getString(2), rs.getObject(3, UUID.class),
                            rs.getBoolean(4), rs.getLong(5), rs.getString(6), rs.getTimestamp(7).toInstant()), departmentId);
        });
    }

    /** Internal classification inside the already-scoped event transaction. */
    String classify(UUID departmentId, String source, String eventType) {
        var rules = jdbc.query("SELECT material FROM handover_source_materiality_rules "
                        + "WHERE department_id = ? AND source = ? AND event_type = ?",
                (rs, index) -> rs.getBoolean(1) ? "MATERIAL" : "NOT_MATERIAL",
                departmentId, source.trim(), eventType.trim());
        if (!rules.isEmpty()) {
            return rules.getFirst();
        }
        return planBaseline(source, eventType) ? "PLAN_BASELINE" : RULE_NOT_CONFIGURED;
    }

    /**
     * Normative plan §7 names PPR set/clear among the configured significant source events.
     * This is recorded as a plan baseline with its own provenance, not as a clinical-owner approval;
     * the owner still ratifies the full list and allowed delay (D-10).
     */
    static boolean planBaseline(String source, String eventType) {
        return "MANUAL_PPR".equals(source.trim())
                && java.util.Set.of("PPR_ADDED", "PPR_REMOVED").contains(eventType.trim());
    }

    private static boolean same(Rule previous, Decision input) {
        return previous.source().equals(input.source().trim()) && previous.eventType().equals(input.eventType().trim())
                && previous.departmentId().equals(input.departmentId()) && previous.material() == input.material()
                && previous.approvalReference().equals(input.approvalReference().trim());
    }

    private static void validate(Decision input) {
        if (input == null || input.requestKey() == null || input.departmentId() == null
                || input.source() == null || input.source().isBlank() || input.source().length() > 100
                || input.eventType() == null || input.eventType().isBlank() || input.eventType().length() > 100
                || input.approvalReference() == null || input.approvalReference().isBlank()
                || input.approvalReference().length() > 500) {
            throw new HandoverFailure(400, "VALIDATION_ERROR",
                    "Потрібні ключ, джерело, тип події, відділення та посилання на явне клінічне рішення.");
        }
    }
}
