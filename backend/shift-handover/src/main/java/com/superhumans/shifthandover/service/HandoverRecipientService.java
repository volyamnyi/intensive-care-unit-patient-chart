package com.superhumans.shifthandover.service;

import com.superhumans.audit.AuditEvent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicit no-show and responsibility reassignment; not proof of notification delivery or arrival. */
public final class HandoverRecipientService {
    public record NoShow(HandoverClinicalService.Mutation mutation, String reason, String type) {
        public NoShow(HandoverClinicalService.Mutation mutation, String reason) {
            this(mutation, reason, "NO_SHOW");
        }

        public NoShow {
            if (!"NO_SHOW".equals(type)) {
                throw failure(400, "VALIDATION_ERROR", "Підтримується лише явна фіксація неприбуття.");
            }
        }
    }
    public record Assign(HandoverClinicalService.Mutation mutation, long doctorId, String reason) {}
    public record ExceptionView(UUID id, String type, int revision, int assignmentEpoch, long expectedDoctorId, long actorId,
            String actorRole, String reason, Instant occurredAt, UUID resolvedByAssignment) {}
    public record AssignmentView(UUID id, int revision, int assignmentEpoch, long previousDoctorId, long doctorId,
            long actorId, String actorRole, String reason, Instant occurredAt, UUID resolvesNoShow) {}
    public record ExceptionPage(List<ExceptionView> items, long total, int page, int size) {}
    public record AssignmentPage(List<AssignmentView> items, long total, int page, int size) {}
    public record EscalationView(UUID id, int revision, long expectedDoctorId, long authorId, long recipientUserId,
            String status, String reason, Instant createdAt, Instant acknowledgedAt, Long acknowledgedBy) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final HandoverUserContext users;
    private final HandoverAudit audit;

    public HandoverRecipientService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx,
            HandoverUserContext users, HandoverAudit audit) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.users = users;
        this.audit = audit;
    }

    public HandoverService.Result noShow(HandoverService.Actor actor, UUID id, NoShow input) {
        var mutation = required(input.mutation());
        reason(input.reason());
        return core.contentCommand(actor, id, mutation.requestKey(), mutation.expectedVersion(), mutation.revision(),
                hash("NO_SHOW", mutation.toString(), input.reason()), "RECIPIENT_NO_SHOW", input.reason(), row -> {
                    awaiting(row);
                    if (!core.mayActAsOutgoing(actor, row)) {
                        throw failure(403, "FORBIDDEN", "Неприбуття фіксує лікар, який здає зміну, або уповноважена особа.");
                    }
                    if (row.noShow()) {
                        throw failure(422, "BUSINESS_RULE", "Неприбуття вже зафіксовано.");
                    }
                    jdbc.update("UPDATE handovers SET no_show = TRUE WHERE id = ?", id);
                    return false;
                }, (row, event) -> {
                    jdbc.update("INSERT INTO handover_no_show_events "
                            + "(id, handover_id, revision, assignment_epoch, expected_doctor_id) VALUES (?, ?, ?, ?, ?)",
                            event, id, row.revision(), row.assignmentEpoch(), row.incoming());
                    createEscalations(actor, row, event, input.reason());
                    audit.append("handover.no_show.record", actor, HandoverService.handoverTarget(id),
                            List.of(new AuditEvent.AuditTarget("NoShowEvent", event.toString(), null)));
                });
    }

    public HandoverService.Result assign(HandoverService.Actor actor, UUID id, Assign input) {
        var mutation = required(input.mutation());
        reason(input.reason());
        if (input.doctorId() <= 0) {
            throw failure(400, "VALIDATION_ERROR", "Вкажіть чинного лікаря.");
        }
        return core.contentCommand(actor, id, mutation.requestKey(), mutation.expectedVersion(), mutation.revision(),
                hash("ASSIGN_RECIPIENT", mutation.toString(), input.doctorId(), input.reason()),
                "RECIPIENT_ASSIGN", input.reason(), row -> {
                    awaiting(row);
                    boolean mayAssign = "ADMINISTRATOR".equals(actor.role())
                            || "HEAD_OF_DEPARTMENT".equals(actor.role())
                            || "DOCTOR".equals(actor.role()) && core.member(actor.id(), row.department(), true);
                    if (!mayAssign) {
                        throw failure(403, "FORBIDDEN", "Немає повноважень перепризначати приймача.");
                    }
                    users.requireDoctor(input.doctorId());
                    if (input.doctorId() == row.outgoing() || input.doctorId() == row.incoming()) {
                        throw failure(422, "BUSINESS_RULE", "Оберіть іншого чинного лікаря цього відділення.");
                    }
                    core.ensureMember(row.department(), input.doctorId());
                    jdbc.update("UPDATE handovers SET current_incoming_doctor_id = ?, "
                            + "assignment_epoch = assignment_epoch + 1, no_show = FALSE WHERE id = ?", input.doctorId(), id);
                    return false;
                }, (row, event) -> {
                    var exceptions = jdbc.query("SELECT id FROM handover_no_show_events "
                                    + "WHERE handover_id = ? AND assignment_epoch = ? ORDER BY revision DESC",
                            (rs, index) -> rs.getObject(1, UUID.class), id, row.assignmentEpoch());
                    jdbc.update("INSERT INTO handover_recipient_assignments (id, handover_id, revision, assignment_epoch, "
                                    + "previous_doctor_id, doctor_id, resolves_no_show_id) VALUES (?, ?, ?, ?, ?, ?, ?)",
                            event, id, row.revision(), row.assignmentEpoch() + 1, row.incoming(), input.doctorId(),
                            exceptions.isEmpty() ? null : exceptions.getFirst());
                    audit.append("handover.recipient.reassign", actor, HandoverService.handoverTarget(id),
                            List.of(new AuditEvent.AuditTarget("RecipientAssignment", event.toString(), null)));
                });
    }

    public ExceptionPage exceptions(HandoverService.Actor actor, UUID id, int page, int size) {
        page(page, size);
        return tx.execute(status -> {
            core.access(actor, core.row(id, false));
            var items = jdbc.query("SELECT n.*, e.actor_id, e.actor_role, e.reason, e.occurred_at, a.id AS resolution "
                            + "FROM handover_no_show_events n JOIN handover_events e ON e.id = n.id "
                            + "LEFT JOIN handover_recipient_assignments a ON a.resolves_no_show_id = n.id "
                            + "WHERE n.handover_id = ? ORDER BY n.assignment_epoch, n.revision, n.id LIMIT ? OFFSET ?",
                    (rs, index) -> new ExceptionView(rs.getObject("id", UUID.class), "NO_SHOW", rs.getInt("revision"),
                            rs.getInt("assignment_epoch"), rs.getLong("expected_doctor_id"), rs.getLong("actor_id"),
                            rs.getString("actor_role"), rs.getString("reason"), rs.getTimestamp("occurred_at").toInstant(),
                            rs.getObject("resolution", UUID.class)), id, size, page * size);
            long total = jdbc.queryForObject("SELECT COUNT(*) FROM handover_no_show_events WHERE handover_id = ?", Long.class, id);
            return new ExceptionPage(List.copyOf(items), total, page, size);
        });
    }

    public AssignmentPage assignments(HandoverService.Actor actor, UUID id, int page, int size) {
        page(page, size);
        return tx.execute(status -> {
            core.access(actor, core.row(id, false));
            var items = jdbc.query("SELECT a.*, e.actor_id, e.actor_role, e.reason, e.occurred_at "
                            + "FROM handover_recipient_assignments a JOIN handover_events e ON e.id = a.id "
                            + "WHERE a.handover_id = ? ORDER BY a.assignment_epoch LIMIT ? OFFSET ?",
                    (rs, index) -> new AssignmentView(rs.getObject("id", UUID.class), rs.getInt("revision"),
                            rs.getInt("assignment_epoch"), rs.getLong("previous_doctor_id"), rs.getLong("doctor_id"),
                            rs.getLong("actor_id"), rs.getString("actor_role"), rs.getString("reason"),
                            rs.getTimestamp("occurred_at").toInstant(), rs.getObject("resolves_no_show_id", UUID.class)),
                    id, size, page * size);
            long total = jdbc.queryForObject("SELECT COUNT(*) FROM handover_recipient_assignments WHERE handover_id = ?", Long.class, id);
            return new AssignmentPage(List.copyOf(items), total, page, size);
        });
    }

    public List<EscalationView> escalations(HandoverService.Actor actor, UUID id) {
        return tx.execute(status -> {
            core.access(actor, core.row(id, false));
            return jdbc.query("SELECT * FROM handover_no_show_escalations WHERE handover_id = ? ORDER BY created_at, id",
                    (rs, index) -> new EscalationView(rs.getObject("id", UUID.class), rs.getInt("revision"),
                            rs.getLong("expected_doctor_id"), rs.getLong("author_id"), rs.getLong("recipient_user_id"),
                            rs.getString("status"), rs.getString("reason"), rs.getTimestamp("created_at").toInstant(),
                            rs.getTimestamp("acknowledged_at") == null ? null : rs.getTimestamp("acknowledged_at").toInstant(),
                            rs.getObject("acknowledged_by", Long.class)), id);
        });
    }

    public EscalationView acknowledge(HandoverService.Actor actor, UUID id, UUID escalationId) {
        return tx.execute(status -> {
            var row = core.row(id, false);
            core.access(actor, row);
            var target = jdbc.query("SELECT * FROM handover_no_show_escalations WHERE id = ? AND handover_id = ?",
                    (rs, index) -> new EscalationView(rs.getObject("id", UUID.class), rs.getInt("revision"),
                            rs.getLong("expected_doctor_id"), rs.getLong("author_id"), rs.getLong("recipient_user_id"),
                            rs.getString("status"), rs.getString("reason"), rs.getTimestamp("created_at").toInstant(),
                            rs.getTimestamp("acknowledged_at") == null ? null : rs.getTimestamp("acknowledged_at").toInstant(),
                            rs.getObject("acknowledged_by", Long.class)), escalationId, id);
            if (target.isEmpty()) {
                throw failure(404, "NOT_FOUND", "Ескалацію не знайдено.");
            }
            boolean allowed = "ADMINISTRATOR".equals(actor.role())
                    || "HEAD_OF_DEPARTMENT".equals(actor.role())
                    || target.getFirst().recipientUserId() == actor.id();
            if (!allowed) {
                throw failure(403, "FORBIDDEN", "Підтвердити ескалацію може завідувач або адресат.");
            }
            if ("PENDING".equals(target.getFirst().status())) {
                int changed = jdbc.update("UPDATE handover_no_show_escalations SET status = 'ACKNOWLEDGED', "
                                + "acknowledged_at = ?, acknowledged_by = ? WHERE id = ? AND status = 'PENDING'",
                        java.sql.Timestamp.from(java.time.Instant.now()), actor.id(), escalationId);
                if (changed == 1) {
                    audit.append("handover.no_show.escalation.acknowledge", actor,
                            HandoverService.handoverTarget(id),
                            List.of(new AuditEvent.AuditTarget("NoShowEscalation", escalationId.toString(), null)));
                }
            }
            return escalations(actor, id).stream().filter(value -> value.id().equals(escalationId)).findFirst()
                    .orElseThrow(() -> failure(404, "NOT_FOUND", "Ескалацію не знайдено."));
        });
    }

    private void createEscalations(HandoverService.Actor actor, HandoverService.Row row, UUID eventId, String reason) {
        List<Long> members = jdbc.query("SELECT user_id FROM handover_department_members "
                        + "WHERE department_id = ? AND active = TRUE ORDER BY user_id",
                (rs, index) -> rs.getLong(1), row.department());
        List<Long> heads = members.stream().filter(member -> users.hasRole(member, "HEAD_OF_DEPARTMENT")).toList();
        if (heads.isEmpty()) {
            heads = jdbc.query("SELECT user_id FROM handover_department_members WHERE department_id = ? "
                            + "AND active = TRUE AND manages_assignments = TRUE ORDER BY user_id",
                    (rs, index) -> rs.getLong(1), row.department());
        }
        if (heads.isEmpty()) {
            heads = users.headOfDepartmentIds();
        }
        if (heads.isEmpty()) {
            throw failure(422, "HANDOVER_RECIPIENT_UNRESOLVED",
                    "Немає завідувача або уповноваженої особи для інформування про неприбуття.");
        }
        for (Long head : heads) {
            jdbc.update("INSERT INTO handover_no_show_escalations (id, handover_id, revision, expected_doctor_id, "
                            + "author_id, reason, recipient_user_id, status, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', ?)",
                    UUID.randomUUID(), row.id(), row.revision(), row.incoming(), actor.id(), reason, head,
                    java.sql.Timestamp.from(java.time.Instant.now()));
        }
    }

    private static void awaiting(HandoverService.Row row) {
        if (!"AWAITING_ACCEPTANCE".equals(row.status())) {
            throw failure(422, "DOCUMENT_LOCKED", "Приймача можна змінити лише до прийняття зданої редакції.");
        }
    }

    private static HandoverClinicalService.Mutation required(HandoverClinicalService.Mutation value) {
        if (value == null) {
            throw failure(400, "VALIDATION_ERROR", "Потрібні параметри редакції.");
        }
        return value;
    }

    private static void reason(String reason) {
        if (reason == null || reason.isBlank() || reason.trim().length() > 500) {
            throw failure(400, "VALIDATION_ERROR", "Вкажіть причину до 500 символів.");
        }
    }

    private static void page(int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw failure(400, "VALIDATION_ERROR", "Некоректні параметри сторінки.");
        }
    }

    private static String hash(Object... fields) {
        StringBuilder encoded = new StringBuilder();
        for (Object field : fields) {
            String value = String.valueOf(field);
            encoded.append(value.length()).append(':').append(value);
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(encoded.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static HandoverFailure failure(int status, String code, String message) {
        return new HandoverFailure(status, code, message);
    }
}
