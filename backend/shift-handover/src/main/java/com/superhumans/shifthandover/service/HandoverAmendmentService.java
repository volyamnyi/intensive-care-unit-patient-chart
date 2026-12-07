package com.superhumans.shifthandover.service;

import com.superhumans.audit.AuditEvent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Separate correction evidence, never a rewrite/reopen of the completed primary handover. */
public final class HandoverAmendmentService {
    public record Create(UUID requestKey, int expectedHandoverVersion, int originalRevision, String content, String reason) {}
    public record Edit(UUID requestKey, int expectedVersion, String content, String reason) {}
    public record Action(UUID requestKey, int expectedVersion) {}
    public record Assign(UUID requestKey, int expectedVersion, long responsibleDoctorId, String reason) {}
    public record Result(UUID id, int version, String status) {}
    public record View(UUID id, UUID handoverId, int originalRevision, int version, String status,
            long authorId, String authorRole, long responsibleDoctorId, String content, String reason,
            Instant createdAt, Instant submittedAt, Long acknowledgedBy, String acknowledgedRole, Instant acknowledgedAt) {
        Result result() { return new Result(id, version, status); }
    }
    public record Page(List<View> items, long total, int page, int size) {}
    private record Changed(Result result, Long previousResponsible, long responsible, String previousContent, String content) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final HandoverUserContext users;
    private final HandoverAudit audit;

    public HandoverAmendmentService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx,
            Clock clock, HandoverUserContext users, HandoverAudit audit) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.users = users;
        this.audit = audit;
    }

    public Result create(HandoverService.Actor actor, UUID parent, Create input) {
        text(input.content(), input.reason());
        if (input.expectedHandoverVersion() < 0 || input.originalRevision() < 1) {
            throw failure(400, "VALIDATION_ERROR", "Потрібні версія передачі й вихідна редакція.");
        }
        return command(actor, parent, input.requestKey(),
                hash("CREATE", input.expectedHandoverVersion(), input.originalRevision(), input.content(), input.reason()),
                "AMENDMENT_CREATE", input.reason(), row -> {
                    author(actor, row, row.outgoing());
                    if (row.version() != input.expectedHandoverVersion() || row.revision() != input.originalRevision()) {
                        throw conflict();
                    }
                    UUID id = UUID.randomUUID();
                    jdbc.update("INSERT INTO handover_amendments (id, handover_id, original_revision, status, author_id, "
                            + "author_role, responsible_doctor_id, reason, content, created_at) "
                            + "VALUES (?, ?, ?, 'DRAFT', ?, ?, ?, ?, ?, ?)", id, parent, row.revision(), actor.id(),
                            actor.role(), row.incoming(), input.reason().trim(), input.content(), Timestamp.from(clock.instant()));
                    return new Changed(new Result(id, 0, "DRAFT"), null, row.incoming(), null, input.content());
                });
    }

    public Result edit(HandoverService.Actor actor, UUID parent, UUID id, Edit input) {
        text(input.content(), input.reason());
        return command(actor, parent, input.requestKey(), hash("EDIT", id, input.expectedVersion(), input.content(), input.reason()),
                "AMENDMENT_EDIT", input.reason(), row -> {
                    View amendment = locked(parent, id, input.expectedVersion());
                    author(actor, row, amendment.authorId());
                    state(amendment, "DRAFT");
                    updated(jdbc.update("UPDATE handover_amendments SET content = ?, reason = ?, version = version + 1 "
                            + "WHERE id = ? AND version = ?", input.content(), input.reason().trim(), id, input.expectedVersion()));
                    return new Changed(new Result(id, amendment.version() + 1, "DRAFT"), amendment.responsibleDoctorId(),
                            amendment.responsibleDoctorId(), amendment.content(), input.content());
                });
    }

    public Result submit(HandoverService.Actor actor, UUID parent, UUID id, Action input) {
        return command(actor, parent, input.requestKey(), hash("SUBMIT", id, input.expectedVersion()),
                "AMENDMENT_SUBMIT", null, row -> {
                    View amendment = locked(parent, id, input.expectedVersion());
                    author(actor, row, amendment.authorId());
                    state(amendment, "DRAFT");
                    updated(jdbc.update("UPDATE handover_amendments SET status = 'SUBMITTED', submitted_at = ?, "
                            + "version = version + 1 WHERE id = ? AND version = ?", Timestamp.from(clock.instant()), id, input.expectedVersion()));
                    return unchangedText(amendment, "SUBMITTED");
                });
    }

    public Result acknowledge(HandoverService.Actor actor, UUID parent, UUID id, Action input) {
        return command(actor, parent, input.requestKey(), hash("ACKNOWLEDGE", id, input.expectedVersion()),
                "AMENDMENT_ACKNOWLEDGE", null, row -> {
                    View amendment = locked(parent, id, input.expectedVersion());
                    state(amendment, "SUBMITTED");
                    if (!("ADMINISTRATOR".equals(actor.role())
                            || "HEAD_OF_DEPARTMENT".equals(actor.role()) && actor.id() != amendment.authorId()
                            || "DOCTOR".equals(actor.role()) && actor.id() == amendment.responsibleDoctorId()
                                    && actor.id() != amendment.authorId())) {
                        throw failure(403, "FORBIDDEN", "Доповнення підтверджує призначений відповідальний лікар.");
                    }
                    updated(jdbc.update("UPDATE handover_amendments SET status = 'ACKNOWLEDGED', acknowledged_by = ?, "
                            + "acknowledged_role = ?, acknowledged_at = ?, version = version + 1 WHERE id = ? AND version = ?",
                            actor.id(), actor.role(), Timestamp.from(clock.instant()), id, input.expectedVersion()));
                    return unchangedText(amendment, "ACKNOWLEDGED");
                });
    }

    public Result assign(HandoverService.Actor actor, UUID parent, UUID id, Assign input) {
        reason(input.reason());
        return command(actor, parent, input.requestKey(), hash("ASSIGN", id, input.expectedVersion(),
                input.responsibleDoctorId(), input.reason()), "AMENDMENT_ASSIGN", input.reason(), row -> {
                    if (!("ADMINISTRATOR".equals(actor.role())
                            || "HEAD_OF_DEPARTMENT".equals(actor.role())
                            || "DOCTOR".equals(actor.role())
                                    && core.member(actor.id(), row.department(), true))) {
                        throw failure(403, "FORBIDDEN", "Немає повноважень призначати відповідального.");
                    }
                    View amendment = locked(parent, id, input.expectedVersion());
                    if ("ACKNOWLEDGED".equals(amendment.status())) {
                        throw failure(422, "DOCUMENT_LOCKED", "Підтверджене доповнення незмінне.");
                    }
                    users.requireDoctor(input.responsibleDoctorId());
                    if (input.responsibleDoctorId() == amendment.authorId()) {
                        throw failure(422, "BUSINESS_RULE", "Вкажіть іншого чинного лікаря цього відділення.");
                    }
                    core.ensureMember(row.department(), input.responsibleDoctorId());
                    updated(jdbc.update("UPDATE handover_amendments SET responsible_doctor_id = ?, version = version + 1 "
                            + "WHERE id = ? AND version = ?", input.responsibleDoctorId(), id, input.expectedVersion()));
                    return new Changed(new Result(id, amendment.version() + 1, amendment.status()),
                            amendment.responsibleDoctorId(), input.responsibleDoctorId(), null, null);
                });
    }

    public View get(HandoverService.Actor actor, UUID parent, UUID id) {
        return tx.execute(status -> {
            core.access(actor, core.row(parent, false));
            return find(parent, id);
        });
    }

    public Page list(HandoverService.Actor actor, UUID parent, int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw failure(400, "VALIDATION_ERROR", "Некоректні параметри сторінки.");
        }
        return tx.execute(status -> {
            core.access(actor, core.row(parent, false));
            var items = jdbc.query("SELECT * FROM handover_amendments WHERE handover_id = ? "
                    + "ORDER BY created_at, id LIMIT ? OFFSET ?", (rs, index) -> map(rs), parent, size, page * size);
            long total = jdbc.queryForObject("SELECT COUNT(*) FROM handover_amendments WHERE handover_id = ?", Long.class, parent);
            return new Page(List.copyOf(items), total, page, size);
        });
    }

    private Result command(HandoverService.Actor actor, UUID parent, UUID key, String hash, String action,
            String reason, Function<HandoverService.Row, Changed> mutation) {
        if (key == null) {
            throw failure(400, "VALIDATION_ERROR", "Потрібен ключ запиту.");
        }
        return tx.execute(status -> {
            var row = core.row(parent, true);
            core.access(actor, row);
            var previous = jdbc.query("SELECT payload_hash, amendment_id, result_version, result_status "
                            + "FROM handover_amendment_commands WHERE handover_id = ? AND actor_id = ? AND request_key = ?",
                    (rs, index) -> {
                        if (!hash.equals(rs.getString(1))) {
                            throw failure(409, "IDEMPOTENCY_CONFLICT", "Ключ запиту вже використано з іншим вмістом.");
                        }
                        return new Result(rs.getObject(2, UUID.class), rs.getInt(3), rs.getString(4));
                    }, parent, actor.id(), key);
            if (!previous.isEmpty()) {
                return previous.getFirst();
            }
            if (!"COMPLETED".equals(row.status())) {
                throw failure(422, "BUSINESS_RULE", "Доповнення доступне лише після завершення передачі.");
            }
            Changed changed = mutation.apply(row);
            Result result = changed.result();
            UUID event = core.event(actor, parent, row.revision(), action, reason);
            jdbc.update("INSERT INTO handover_amendment_history (event_id, amendment_id, version, status, "
                            + "previous_responsible, responsible, previous_content, content) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    event, result.id(), result.version(), result.status(), changed.previousResponsible(),
                    changed.responsible(), changed.previousContent(), changed.content());
            jdbc.update("INSERT INTO handover_amendment_commands (handover_id, actor_id, request_key, payload_hash, "
                            + "amendment_id, result_version, result_status) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    parent, actor.id(), key, hash, result.id(), result.version(), result.status());
            audit.append(amendmentAction(action), actor, HandoverService.handoverTarget(parent),
                    List.of(HandoverService.eventTarget(event),
                            new AuditEvent.AuditTarget("HandoverAmendment", result.id().toString(), null)));
            return result;
        });
    }

    private static String amendmentAction(String action) {
        return switch (action) {
            case "AMENDMENT_CREATE" -> "handover.amendment.create";
            case "AMENDMENT_EDIT" -> "handover.amendment.edit";
            case "AMENDMENT_SUBMIT" -> "handover.amendment.submit";
            case "AMENDMENT_ACKNOWLEDGE" -> "handover.amendment.acknowledge";
            case "AMENDMENT_ASSIGN" -> "handover.amendment.recipient_assign";
            default -> throw failure(400, "VALIDATION_ERROR", "Невідома дія доповнення.");
        };
    }

    private View locked(UUID parent, UUID id, int expectedVersion) {
        if (expectedVersion < 0) {
            throw failure(400, "VALIDATION_ERROR", "Потрібна версія доповнення.");
        }
        View value = find(parent, id);
        if (value.version() != expectedVersion) {
            throw conflict();
        }
        return value; // Parent FOR UPDATE serializes amendment commands and responsible reassignment.
    }

    private View find(UUID parent, UUID id) {
        return jdbc.query("SELECT * FROM handover_amendments WHERE handover_id = ? AND id = ?",
                (rs, index) -> map(rs), parent, id).stream().findFirst()
                .orElseThrow(() -> failure(404, "NOT_FOUND", "Доповнення не знайдено."));
    }

    private static View map(ResultSet rs) throws SQLException {
        return new View(rs.getObject("id", UUID.class), rs.getObject("handover_id", UUID.class),
                rs.getInt("original_revision"), rs.getInt("version"), rs.getString("status"), rs.getLong("author_id"),
                rs.getString("author_role"), rs.getLong("responsible_doctor_id"), rs.getString("content"),
                rs.getString("reason"), instant(rs, "created_at"), instant(rs, "submitted_at"),
                rs.getObject("acknowledged_by", Long.class), rs.getString("acknowledged_role"), instant(rs, "acknowledged_at"));
    }

    private static Instant instant(ResultSet rs, String field) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(field);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static Changed unchangedText(View value, String next) {
        return new Changed(new Result(value.id(), value.version() + 1, next),
                value.responsibleDoctorId(), value.responsibleDoctorId(), null, null);
    }

    private void author(HandoverService.Actor actor, HandoverService.Row row, long authorId) {
        if ("ADMINISTRATOR".equals(actor.role())) {
            return;
        }
        if ("HEAD_OF_DEPARTMENT".equals(actor.role())) {
            return;
        }
        if (actor.id() == authorId && "DOCTOR".equals(actor.role())) {
            return;
        }
        throw failure(403, "FORBIDDEN", "Доповнення створює та подає призначений лікар-автор.");
    }

    private static void state(View value, String required) {
        if (!required.equals(value.status())) {
            throw failure(422, "DOCUMENT_LOCKED", "Дія недоступна для поточного стану доповнення.");
        }
    }

    private static void text(String content, String reason) {
        reason(reason);
        if (content == null || content.isBlank() || content.length() > 20000) {
            throw failure(400, "VALIDATION_ERROR", "Вкажіть зміст доповнення до 20000 символів.");
        }
    }

    private static void reason(String reason) {
        if (reason == null || reason.isBlank() || reason.trim().length() > 500) {
            throw failure(400, "VALIDATION_ERROR", "Вкажіть причину до 500 символів.");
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

    private static HandoverFailure conflict() {
        return failure(409, "VERSION_CONFLICT", "Доповнення або вихідна редакція змінилися. Оновіть дані.");
    }

    private static void updated(int affected) {
        if (affected != 1) {
            throw conflict();
        }
    }

    private static HandoverFailure failure(int status, String code, String message) {
        return new HandoverFailure(status, code, message);
    }
}
