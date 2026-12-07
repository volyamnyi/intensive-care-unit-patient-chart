package com.superhumans.shifthandover.service;

import com.superhumans.audit.AuditEvent;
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
    private final HandoverAudit audit;

    public HandoverNextShiftService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            HandoverAudit audit) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.audit = audit;
    }

    public NextShiftView createNext(HandoverService.Actor actor, UUID originalId, NextShiftRequest input) {
        if (input == null || input.requestKey() == null || input.originalRevision() < 1 || input.incomingDate() == null
                || input.outgoingDoctorId() <= 0 || input.incomingDoctorId() <= 0 || input.outgoingDoctorId() == input.incomingDoctorId()
                || input.reason() == null || input.reason().isBlank() || input.reason().length() > 500
                || input.taskIds() == null || input.taskIds().stream().anyMatch(java.util.Objects::isNull)
                || input.taskIds().size() != input.taskIds().stream().distinct().count()) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректний явний запит на наступну зміну.");
        }
        return tx.execute(status -> {
            var original = core.row(originalId, true);
            core.access(actor, original);
            if (!("ADMINISTRATOR".equals(actor.role())
                    || "HEAD_OF_DEPARTMENT".equals(actor.role())
                    || "DOCTOR".equals(actor.role())
                            && core.member(actor.id(), original.department(), true))) {
                throw new HandoverFailure(403, "FORBIDDEN", "Потрібне право призначення.");
            }
            String hash = hash(input);
            var previous = jdbc.query("SELECT payload_hash, next_link_id FROM handover_next_requests "
                            + "WHERE original_handover_id = ? AND actor_id = ? AND request_key = ?",
                    (rs, index) -> {
                        if (!hash.equals(rs.getString(1))) {
                            throw new HandoverFailure(409, "IDEMPOTENCY_CONFLICT", "Ключ запиту вже використано з іншим вмістом.");
                        }
                        return rs.getObject(2, UUID.class);
                    }, originalId, actor.id(), input.requestKey());
            if (!previous.isEmpty()) {
                return replay(previous.getFirst());
            }
            if (!"COMPLETED".equals(original.status()) || original.revision() != input.originalRevision()
                    || original.assignmentEpoch() != input.assignmentEpoch()) {
                throw new HandoverFailure(422, "DOCUMENT_LOCKED", "Наступна зміна доступна лише після завершення точної вихідної передачі.");
            }
            if (!input.incomingDate().isAfter(original.date())) {
                throw new HandoverFailure(422, "BUSINESS_RULE", "Наступна зміна має бути пізніше вихідної.");
            }
            UUID next = UUID.randomUUID();
            HandoverService.Result result = core.create(actor, original.department(), input.incomingDate(),
                    input.outgoingDoctorId(), input.incomingDoctorId());
            next = result.id();
            for (UUID task : input.taskIds()) {
                if (jdbc.queryForObject("SELECT COUNT(*) FROM handover_tasks WHERE task_id = ? AND handover_id = ? "
                                + "AND status NOT IN ('COMPLETED','CANCELLED')",
                        Integer.class, task, originalId) != 1) {
                    throw new HandoverFailure(422, "BUSINESS_RULE", "Завдання має належати вихідній передачі.");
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
                includeTaskPatient(next, originalId, task);
            }
            jdbc.update("INSERT INTO handover_next_requests (original_handover_id, actor_id, request_key, payload_hash, next_link_id) "
                    + "VALUES (?, ?, ?, ?, ?)", originalId, actor.id(), input.requestKey(), hash, link);
            audit.append("handover.next_shift.create", actor, HandoverService.handoverTarget(originalId),
                    List.of(new AuditEvent.AuditTarget("Handover", next.toString(), null),
                            new AuditEvent.AuditTarget("NextShiftLink", link.toString(), null)));
            return new NextShiftView(link, originalId, original.revision(), next, original.assignmentEpoch(), input.reason(),
                    input.taskIds().stream().sorted().toList());
        });
    }

    /**
     * Carries the patient inclusion reason, not stale clinical prose. The next
     * outgoing doctor must fill and attest the new revision before it can be submitted.
     */
    private void includeTaskPatient(UUID nextHandover, UUID originalHandover, UUID taskId) {
        var tasks = jdbc.query("SELECT prescription_list_id FROM handover_tasks WHERE task_id = ?", (rs, index) ->
                rs.getObject(1, UUID.class), taskId);
        if (tasks.isEmpty() || tasks.getFirst() == null) {
            return;
        }
        UUID listId = tasks.getFirst();
        Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots "
                + "WHERE handover_id = ? AND revision = 1 AND prescription_list_id = ?", Integer.class, nextHandover, listId);
        if (exists != null && exists > 0) {
            return;
        }
        var cards = jdbc.query("SELECT patient_id, department_id, hospitalization_id, episode_status, prescription_snapshot, "
                        + "prescription_list_version FROM handover_patient_snapshots "
                        + "WHERE handover_id = ? AND revision = 1 AND prescription_list_id = ?",
                (rs, index) -> new TaskPatient(rs.getLong(1), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5), rs.getInt(6)),
                originalHandover, listId);
        if (cards.isEmpty()) {
            throw new HandoverFailure(422, "BUSINESS_RULE", "Картка пацієнта для завдання не знайдена у вихідній передачі.");
        }
        TaskPatient patient = cards.getFirst();
        jdbc.update("INSERT INTO handover_patient_snapshots (id, handover_id, revision, episode_id, prescription_list_id, "
                        + "patient_id, department_id, hospitalization_id, episode_version, episode_status, ward, bed, "
                        + "inclusion_reason, content, prescription_snapshot, prescription_list_version) "
                        + "VALUES (?, ?, 1, NULL, ?, ?, ?, ?, 0, ?, NULL, NULL, 'TASK', ?, ?, ?)",
                UUID.randomUUID(), nextHandover, listId, patient.patientId(), patient.departmentId(),
                patient.hospitalizationId(), patient.listStatus(), HandoverClinicalContent.encode(java.util.Map.of()),
                patient.prescriptionSnapshot(), patient.listVersion());
        core.touchContent(nextHandover);
    }

    private NextShiftView replay(UUID link) {
        var tasks = jdbc.query("SELECT task_id FROM handover_next_tasks WHERE next_link_id = ? ORDER BY task_id",
                (rs, index) -> rs.getObject(1, UUID.class), link);
        return jdbc.query("SELECT original_handover_id, original_revision, next_handover_id, assignment_epoch, reason "
                        + "FROM handover_next_links WHERE id = ?",
                (rs, index) -> new NextShiftView(link, rs.getObject(1, UUID.class), rs.getInt(2),
                        rs.getObject(3, UUID.class), rs.getInt(4), rs.getString(5), tasks), link).getFirst();
    }

    private record TaskPatient(long patientId, UUID departmentId, UUID hospitalizationId, String listStatus,
            String prescriptionSnapshot, int listVersion) {}

    private static String hash(NextShiftRequest input) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(input.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
