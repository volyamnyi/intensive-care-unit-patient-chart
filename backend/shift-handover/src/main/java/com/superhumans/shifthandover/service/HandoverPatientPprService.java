package com.superhumans.shifthandover.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Patient-scoped PPR registry and immutable history (owner decisions Р-06/Р-08, #505).
 *
 * <p>The flag belongs to a verified patient inside a department — not to a prescription
 * list and not to a shift — and it lives until a doctor explicitly clears it. This phase
 * provides the read model consumed by the command service (#510) and never writes:
 * absence means "no decision", an inactive row means "explicitly cleared", and only an
 * active row carries a current comment.
 */
public final class HandoverPatientPprService {
    public static final int MAX_BATCH = 500;

    public record State(UUID departmentId, long patientId, boolean active, String comment, long version,
            long lastActorId, String lastActorRole, Instant lastChangedAt) {}

    public record Event(UUID id, UUID departmentId, long patientId, long version, String eventType,
            boolean oldActive, boolean newActive, String oldComment, String newComment,
            long actorId, String actorRole, Instant occurredAt) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public HandoverPatientPprService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    /** Batch read for the roster; unknown patients are omitted, never synthesized as "not PPR". */
    public List<State> states(HandoverService.Actor actor, UUID departmentId, Collection<Long> patientIds) {
        requireTarget(actor, departmentId);
        List<Long> ids = validatedIds(patientIds);
        if (ids.isEmpty()) {
            return List.of();
        }
        return tx.execute(status -> {
            requireAccess(actor, departmentId);
            String placeholders = String.join(", ", Collections.nCopies(ids.size(), "?"));
            List<Object> params = new ArrayList<>();
            params.add(departmentId);
            params.addAll(ids);
            return List.copyOf(jdbc.query("SELECT department_id, patient_id, active, comment, version, "
                            + "last_actor_id, last_actor_role, last_changed_at FROM patient_ppr_state "
                            + "WHERE department_id = ? AND patient_id IN (" + placeholders + ") "
                            + "ORDER BY patient_id",
                    (rs, index) -> new State(rs.getObject(1, UUID.class), rs.getLong(2), rs.getBoolean(3),
                            rs.getString(4), rs.getLong(5), rs.getLong(6), rs.getString(7),
                            rs.getTimestamp(8).toInstant()),
                    params.toArray()));
        });
    }

    /** Full append-only history of one patient, oldest first; an empty list means "no decisions". */
    public List<Event> history(HandoverService.Actor actor, UUID departmentId, long patientId) {
        requireTarget(actor, departmentId);
        if (patientId <= 0) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректний ідентифікатор пацієнта.");
        }
        return tx.execute(status -> {
            requireAccess(actor, departmentId);
            return List.copyOf(jdbc.query("SELECT id, department_id, patient_id, version, event_type, old_active, "
                            + "new_active, old_comment, new_comment, actor_id, actor_role, occurred_at "
                            + "FROM patient_ppr_events WHERE department_id = ? AND patient_id = ? "
                            + "ORDER BY version",
                    (rs, index) -> new Event(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                            rs.getLong(3), rs.getLong(4), rs.getString(5), rs.getBoolean(6), rs.getBoolean(7),
                            rs.getString(8), rs.getString(9), rs.getLong(10), rs.getString(11),
                            rs.getTimestamp(12).toInstant()),
                    departmentId, patientId));
        });
    }

    private void requireAccess(HandoverService.Actor actor, UUID departmentId) {
        if (!core.departmentAccess(actor, departmentId)) {
            throw new HandoverFailure(404, "NOT_FOUND", "Відділення недоступне.");
        }
    }

    private static void requireTarget(HandoverService.Actor actor, UUID departmentId) {
        if (actor == null || departmentId == null) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Потрібні користувач і відділення.");
        }
    }

    private static List<Long> validatedIds(Collection<Long> patientIds) {
        if (patientIds == null) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Потрібен список пацієнтів.");
        }
        if (patientIds.size() > MAX_BATCH) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Забагато пацієнтів в одному запиті.");
        }
        List<Long> ids = new ArrayList<>(patientIds.size());
        for (Long id : patientIds) {
            if (id == null || id <= 0) {
                throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректний ідентифікатор пацієнта.");
            }
            ids.add(id);
        }
        return List.copyOf(ids);
    }
}