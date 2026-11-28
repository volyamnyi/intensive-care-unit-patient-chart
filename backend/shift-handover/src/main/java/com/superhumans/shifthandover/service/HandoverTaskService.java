package com.superhumans.shifthandover.service;

import com.superhumans.handovercontract.HandoverEpisodeReader;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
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
    private final Supplier<HandoverEpisodeReader> episodes;

    public HandoverTaskService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock) {
        this(core, jdbc, tx, clock, () -> null);
    }

    public HandoverTaskService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            Supplier<HandoverEpisodeReader> episodes) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.episodes = episodes;
    }

    public TaskView create(HandoverService.Actor actor, UUID handoverId, int revision, TaskCreate input) {
        validate(input);
        return tx.execute(status -> {
            var row = core.row(handoverId, true);
            core.access(actor, row);
            if (!core.mayActAsOutgoing(actor, row) || !HandoverService.editable(row) || revision != row.revision()) {
                throw failure(422, "DOCUMENT_LOCKED", "Tasks editable only by outgoing before submit.");
            }
            UUID taskId = input.taskId() == null ? UUID.randomUUID() : input.taskId();
            var existing = jdbc.query("SELECT task_id FROM handover_tasks WHERE task_id = ?",
                    (rs, index) -> rs.getObject(1, UUID.class), taskId);
            if (!existing.isEmpty()) {
                var previous = task(taskId);
                if (!previous.handoverId().equals(handoverId) || previous.version() != 0
                        || !Objects.equals(previous.episodeId(), input.episodeId())
                        || !Objects.equals(previous.patientId(), input.patientId())
                        || !Objects.equals(previous.source(), input.source().trim())
                        || !Objects.equals(previous.action(), input.action().trim())
                        || !Objects.equals(previous.responsible(), input.responsible())
                        || !Objects.equals(previous.dueAt(), input.dueAt())
                        || !Objects.equals(previous.dueCondition(), input.dueCondition())
                        || !Objects.equals(previous.reason(), input.reason())
                        || !Objects.equals(previous.sourceEventId(), input.sourceEventId())
                        || !Objects.equals(previous.status(), taskStatus(input.status()))) {
                    throw failure(409, "IDEMPOTENCY_CONFLICT", "Task identity already used with different content.");
                }
                return previous;
            }
            Timestamp now = Timestamp.from(clock.instant());
            jdbc.update("INSERT INTO handover_tasks (task_id, handover_id, episode_id, patient_id, source, action, due_at, "
                            + "due_condition, responsible, status, reason, source_event_id, version, created_at, updated_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)", taskId, handoverId, input.episodeId(),
                    input.patientId(), input.source().trim(), input.action().trim(), timestamp(input.dueAt()), input.dueCondition(),
                    input.responsible(), taskStatus(input.status()), input.reason(), input.sourceEventId(), now, now);
            includePatientCard(row, input);
            changed(actor, row, "TASK_CREATED", input.reason());
            return task(taskId);
        });
    }

    public TaskView update(HandoverService.Actor actor, UUID taskId, TaskUpdate input) {
        return tx.execute(status -> {
            UUID handoverId = jdbc.queryForObject("SELECT handover_id FROM handover_tasks WHERE task_id = ?", UUID.class, taskId);
            var row = core.row(handoverId, true);
            core.access(actor, row);
            if (!core.mayActAsOutgoing(actor, row) || !HandoverService.editable(row)) {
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
            changed(actor, row, "TASK_CHANGED", input.reason());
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
        // Current live tasks are separate from the immutable submit snapshot; acceptance never auto-completes them.
        return tx.execute(status -> {
            var row = core.row(handoverId, false);
            core.access(actor, row);
            if (revision != row.revision()) {
                throw failure(409, "HANDOVER_REVISION_CHANGED", "Редакція змінилася. Оновіть дані.");
            }
            return jdbc.query("SELECT task_id FROM handover_tasks WHERE handover_id = ? "
                            + "AND status NOT IN ('COMPLETED','CANCELLED') ORDER BY due_at NULLS LAST, task_id",
                    (rs, index) -> rs.getObject(1, UUID.class), handoverId).stream().map(this::task).toList();
        });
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

    /**
     * An episode-scoped open task is an explicit non-PPR inclusion reason. It never
     * changes the PPR flag and it never completes or creates a clinical prescription.
     */
    private void includePatientCard(HandoverService.Row row, TaskCreate input) {
        if (input.episodeId() == null) {
            return;
        }
        HandoverEpisodeReader reader = episodes.get();
        if (reader == null) {
            throw failure(503, "HANDOVER_SOURCES_UNAVAILABLE", "Джерело епізодів недоступне.");
        }
        var episode = ManualHandoverSourceGuard.read(reader, input.episodeId());
        if (episode == null || !input.episodeId().equals(episode.id())
                || !row.department().equals(episode.departmentId())
                || input.patientId() != null && input.patientId() != episode.patientId()) {
            throw failure(404, "NOT_FOUND", "Епізод не знайдено у відділенні передачі.");
        }
        Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots "
                + "WHERE handover_id = ? AND revision = ? AND episode_id = ?", Integer.class,
                row.id(), row.revision(), episode.id());
        if (exists != null && exists > 0) {
            return;
        }
        jdbc.update("INSERT INTO handover_patient_snapshots (id, handover_id, revision, episode_id, patient_id, "
                        + "department_id, hospitalization_id, episode_version, episode_status, ward, bed, inclusion_reason, content) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'TASK', ?)",
                UUID.randomUUID(), row.id(), row.revision(), episode.id(), episode.patientId(), episode.departmentId(),
                episode.hospitalizationId(), episode.version(), episode.status(), episode.ward(), episode.bed(),
                HandoverClinicalContent.encode(java.util.Map.of()));
    }

    private void changed(HandoverService.Actor actor, HandoverService.Row row, String action, String reason) {
        core.touchContent(row.id());
        jdbc.update("UPDATE handovers SET version = version + 1, status = CASE WHEN status = 'READY_TO_SUBMIT' "
                + "THEN 'DRAFT' ELSE status END WHERE id = ?", row.id());
        core.event(actor, row.id(), row.revision(), action, reason);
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
