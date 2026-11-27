package com.superhumans.shifthandover.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Stable task IDs, separate live status and immutable submitted snapshots; no clinical completion side effects. */
public final class HandoverTaskService {
    public record TaskCreate(UUID taskId, UUID episodeId, Long patientId, String source, String action,
            Instant dueAt, String dueCondition, String responsible, String status, String reason, UUID sourceEventId) {}
    public record TaskUpdate(long expectedVersion, String status, String reason, String responsible, Instant dueAt, String dueCondition) {}
    public record TaskView(UUID taskId, UUID handoverId, UUID episodeId, Long patientId, String source, String action,
            Instant dueAt, String dueCondition, String responsible, String status, boolean overdue, String reason,
            long version, Instant createdAt, Instant updatedAt, UUID sourceEventId) {}
    public record TaskSnapshot(UUID taskId, UUID handoverId, int revision, Long patientId, UUID episodeId, String source,
            String action, Instant dueAt, String dueCondition, String responsible, String status, String reason,
            long taskVersion, String snapshotJson) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    public HandoverTaskService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
    }

    public TaskView create(HandoverService.Actor actor, UUID handoverId, int revision, TaskCreate input) {
        validate(input);
        return tx.execute(status -> {
            var row = core.row(handoverId, true);
            core.access(actor, row);
            if (actor.id() != row.outgoing() || !HandoverService.editable(row) || revision != row.revision()) {
                throw failure(422, "DOCUMENT_LOCKED", "Tasks editable only by outgoing before submit.");
            }
            UUID taskId = input.taskId() == null ? UUID.randomUUID() : input.taskId();
            Timestamp now = Timestamp.from(clock.instant());
            jdbc.update("INSERT INTO handover_tasks (task_id, handover_id, episode_id, patient_id, source, action, due_at, "
                            + "due_condition, responsible, status, reason, source_event_id, version, created_at, updated_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)", taskId, handoverId, input.episodeId(),
                    input.patientId(), input.source().trim(), input.action().trim(), timestamp(input.dueAt()), input.dueCondition(),
                    input.responsible(), taskStatus(input.status()), input.reason(), input.sourceEventId(), now, now);
            return task(taskId);
        });
    }

    public TaskView update(HandoverService.Actor actor, UUID taskId, TaskUpdate input) {
        return tx.execute(status -> {
            UUID handoverId = jdbc.queryForObject("SELECT handover_id FROM handover_tasks WHERE task_id = ?", UUID.class, taskId);
            var row = core.row(handoverId, true);
            core.access(actor, row);
            if (actor.id() != row.outgoing() || !HandoverService.editable(row)) {
                throw failure(422, "DOCUMENT_LOCKED", "Task changes require outgoing before submit.");
            }
            if (input == null || input.expectedVersion() < 0 || !List.of("SCHEDULED", "IN_PROGRESS", "COMPLETED", "CANCELLED", "UNKNOWN")
                    .contains(taskStatus(input.status())) || "CANCELLED".equals(taskStatus(input.status()))
                            && (input.reason() == null || input.reason().isBlank())) {
                throw failure(400, "VALIDATION_ERROR", "Invalid task state/version.");
            }
            int updated = jdbc.update("UPDATE handover_tasks SET status = ?, reason = ?, responsible = ?, due_at = ?, "
                            + "due_condition = ?, version = version + 1, updated_at = ? WHERE task_id = ? AND version = ?",
                    taskStatus(input.status()), input.reason(), input.responsible(), timestamp(input.dueAt()), input.dueCondition(),
                    Timestamp.from(clock.instant()), taskId, input.expectedVersion());
            if (updated != 1) {
                throw failure(409, "VERSION_CONFLICT", "Task changed.");
            }
            return task(taskId);
        });
    }

    public List<TaskView> list(HandoverService.Actor actor, UUID handoverId) {
        return tx.execute(status -> {
            core.access(actor, core.row(handoverId, false));
            return jdbc.query("SELECT task_id FROM handover_tasks WHERE handover_id = ? ORDER BY due_at NULLS LAST, task_id",
                    (rs, index) -> rs.getObject(1, UUID.class), handoverId).stream().map(this::task).toList();
        });
    }

    public List<TaskView> openTasks(HandoverService.Actor actor, UUID handoverId, int revision) {
        // Current live tasks are separate from snapshot; accepted handover never auto-completes them.
        return list(actor, handoverId).stream().filter(value -> !"COMPLETED".equals(value.status()) && !"CANCELLED".equals(value.status())).toList();
    }

    public List<TaskSnapshot> snapshots(HandoverService.Actor actor, UUID handoverId, int revision) {
        return tx.execute(status -> {
            core.access(actor, core.row(handoverId, false));
            return jdbc.query("SELECT * FROM handover_task_snapshots WHERE handover_id = ? AND revision = ? ORDER BY task_id",
                    (rs, index) -> new TaskSnapshot(rs.getObject("task_id", UUID.class), rs.getObject("handover_id", UUID.class),
                            rs.getInt("revision"), rs.getObject("patient_id", Long.class), rs.getObject("episode_id", UUID.class),
                            rs.getString("source"), rs.getString("action"), instant(rs.getTimestamp("due_at")),
                            rs.getString("due_condition"), rs.getString("responsible"), rs.getString("status"), rs.getString("reason"),
                            rs.getLong("task_version"), rs.getString("snapshot_json")), handoverId, revision);
        });
    }

    private TaskView task(UUID taskId) {
        var rows = jdbc.query("SELECT * FROM handover_tasks WHERE task_id = ?", (rs, index) -> {
            Instant due = instant(rs.getTimestamp("due_at"));
            Instant updated = rs.getTimestamp("updated_at").toInstant();
            String status = rs.getString("status");
            boolean overdue = due != null && due.isBefore(clock.instant()) && !status.equals("COMPLETED") && !status.equals("CANCELLED");
            return new TaskView(rs.getObject("task_id", UUID.class), rs.getObject("handover_id", UUID.class),
                    rs.getObject("episode_id", UUID.class), rs.getObject("patient_id", Long.class), rs.getString("source"),
                    rs.getString("action"), due, rs.getString("due_condition"), rs.getString("responsible"), status, overdue,
                    rs.getString("reason"), rs.getLong("version"), rs.getTimestamp("created_at").toInstant(), updated,
                    rs.getObject("source_event_id", UUID.class));
        }, taskId);
        if (rows.isEmpty()) {
            throw failure(404, "NOT_FOUND", "Task not found.");
        }
        return rows.getFirst();
    }

    private static void validate(TaskCreate input) {
        if (input == null || input.source() == null || input.source().isBlank() || input.action() == null || input.action().isBlank()
                || input.action().length() > 2000 || !List.of("SCHEDULED", "IN_PROGRESS", "COMPLETED", "CANCELLED", "UNKNOWN")
                        .contains(taskStatus(input.status())) || "CANCELLED".equals(taskStatus(input.status()))
                                && (input.reason() == null || input.reason().isBlank()) || input.responsible() == null
                                && !"UNKNOWN".equals(taskStatus(input.status()))) {
            throw failure(400, "VALIDATION_ERROR", "source/action/responsible/status required; no invented task.");
        }
        Objects.requireNonNull(input.source());
    }

    private static String taskStatus(String status) {
        return status == null ? "UNKNOWN" : status;
    }

    private static Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private static HandoverFailure failure(int status, String code, String message) {
        return new HandoverFailure(status, code, message);
    }
}
