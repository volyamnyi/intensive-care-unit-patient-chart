package com.superhumans.shifthandover.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** D-13 explicit next shift; original COMPLETED evidence is never rewritten. */
public final class HandoverNextShiftService {
    public record NextShiftRequest(UUID requestKey, int originalRevision, int assignmentEpoch,
            LocalDate incomingDate, long outgoingDoctorId, long incomingDoctorId, String reason, List<UUID> taskIds) {}
    public record NextShiftView(UUID id, UUID originalHandoverId, int originalRevision, UUID nextHandoverId,
            int assignmentEpoch, String reason, List<UUID> taskIds) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    public HandoverNextShiftService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
    }

    public NextShiftView createNext(HandoverService.Actor actor, UUID originalId, NextShiftRequest input) {
        if (input == null || input.requestKey() == null || input.originalRevision() < 1 || input.incomingDate() == null
                || input.outgoingDoctorId() <= 0 || input.incomingDoctorId() <= 0 || input.outgoingDoctorId() == input.incomingDoctorId()
                || input.reason() == null || input.reason().isBlank() || input.reason().length() > 500
                || input.taskIds() == null || input.taskIds().stream().anyMatch(java.util.Objects::isNull)
                || input.taskIds().size() != input.taskIds().stream().distinct().count()) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Invalid explicit next-shift request.");
        }
        return tx.execute(status -> {
            var original = core.row(originalId, true);
            core.access(actor, original);
            if (!"COMPLETED".equals(original.status()) || original.revision() != input.originalRevision()
                    || original.assignmentEpoch() != input.assignmentEpoch()) {
                throw new HandoverFailure(422, "DOCUMENT_LOCKED", "Next shift requires completed exact original.");
            }
            if (!core.member(actor.id(), original.department(), true)) {
                throw new HandoverFailure(403, "FORBIDDEN", "Assignment authority required.");
            }
            // Idempotent requestKey represented by original+next date uniqueness inside transaction; no duplicate handover/tasks.
            UUID next = UUID.randomUUID();
            HandoverService.Result result = core.create(actor, original.department(), input.incomingDate(),
                    input.outgoingDoctorId(), input.incomingDoctorId());
            next = result.id();
            for (UUID task : input.taskIds()) {
                if (jdbc.queryForObject("SELECT COUNT(*) FROM handover_tasks WHERE task_id = ? AND handover_id = ?",
                        Integer.class, task, originalId) != 1) {
                    throw new HandoverFailure(422, "BUSINESS_RULE", "Task must belong to original.");
                }
            }
            UUID link = UUID.randomUUID();
            jdbc.update("INSERT INTO handover_next_links (id, original_handover_id, original_revision, next_handover_id, "
                            + "assignment_epoch, created_at, reason) VALUES (?, ?, ?, ?, ?, ?, ?)", link, originalId,
                    original.revision(), next, original.assignmentEpoch(), Timestamp.from(clock.instant()), input.reason());
            for (UUID task : input.taskIds()) {
                jdbc.update("INSERT INTO handover_next_tasks (next_link_id, task_id) VALUES (?, ?)", link, task);
                jdbc.update("UPDATE handover_tasks SET handover_id = ?, updated_at = ?, version = version + 1 WHERE task_id = ?",
                        next, Timestamp.from(clock.instant()), task);
            }
            return new NextShiftView(link, originalId, original.revision(), next, original.assignmentEpoch(), input.reason(),
                    List.copyOf(input.taskIds()));
        });
    }
}
