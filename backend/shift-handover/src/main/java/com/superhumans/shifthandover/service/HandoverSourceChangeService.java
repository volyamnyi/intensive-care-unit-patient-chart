package com.superhumans.shifthandover.service;

import com.superhumans.audit.AuditEvent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Known material source changes are recorded against the exact revision and block
 * stale acceptance until the outgoing doctor explicitly applies or dismisses them.
 * A dismissal is a recorded decision, never a claim that the source did not change.
 */
public final class HandoverSourceChangeService {
    public record Change(UUID id, UUID handoverId, int revision, UUID sourceEventId, UUID prescriptionListId,
            String changeType, String status, Instant createdAt, Instant resolvedAt, Long resolvedBy, String reason) {}
    public record Resolve(UUID requestKey, int expectedVersion, int revision, String status, String reason) {}

    private static final List<String> EDITABLE = List.of("DRAFT", "RETURNED", "READY_TO_SUBMIT");

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final HandoverAudit audit;

    public HandoverSourceChangeService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            HandoverAudit audit) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.audit = audit;
    }

    public List<Change> list(HandoverService.Actor actor, UUID handoverId) {
        return tx.execute(status -> {
            core.access(actor, core.row(handoverId, false));
            return query(handoverId, null);
        });
    }

    public List<Change> list(HandoverService.Actor actor, UUID handoverId, int revision) {
        return tx.execute(status -> {
            core.access(actor, core.row(handoverId, false));
            return query(handoverId, revision);
        });
    }

    /** Internal, already-scoped read used by the aggregate state machine. */
    public List<Change> pending(UUID handoverId, int revision) {
        return query(handoverId, revision).stream().filter(change -> "PENDING".equals(change.status())).toList();
    }

    public int pendingCount(UUID handoverId, int revision) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_changes "
                + "WHERE handover_id = ? AND revision = ? AND status = 'PENDING'", Integer.class, handoverId, revision);
        return count == null ? 0 : count;
    }

    /**
     * Called inside the source-ingest transaction. The unique key makes redelivery of
     * the same event idempotent; an older source version is rejected before this point.
     */
    void record(UUID handoverId, int revision, UUID eventId, UUID prescriptionListId, String changeType) {
        Integer existing = jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_changes "
                + "WHERE handover_id = ? AND revision = ? AND source_event_id = ?", Integer.class,
                handoverId, revision, eventId);
        if (existing != null && existing > 0) {
            return;
        }
        jdbc.update("INSERT INTO handover_source_changes (id, handover_id, revision, source_event_id, prescription_list_id, "
                        + "change_type, status, created_at) VALUES (?, ?, ?, ?, ?, ?, 'PENDING', ?)",
                UUID.randomUUID(), handoverId, revision, eventId, prescriptionListId, changeType,
                Timestamp.from(clock.instant()));
    }

    public HandoverService.Result resolve(HandoverService.Actor actor, UUID handoverId, UUID changeId, Resolve input) {
        if (input == null || input.requestKey() == null || input.expectedVersion() < 0 || input.revision() < 1
                || input.status() == null || !List.of("APPLIED", "DISMISSED").contains(input.status())
                || input.reason() == null || input.reason().isBlank() || input.reason().length() > 1000) {
            throw new HandoverFailure(400, "VALIDATION_ERROR",
                    "Потрібні ключ запиту, версія, редакція, рішення про застосування або відхилення і причина.");
        }
        String hash = hash(changeId + ":" + hash(input));
        return core.contentCommand(actor, handoverId, input.requestKey(), input.expectedVersion(), input.revision(),
                hash, "SOURCE_CHANGE_" + input.status(), input.reason(), row -> {
                    if (row.outgoing() != actor.id() && !core.administrative(actor, row, false)) {
                        throw new HandoverFailure(403, "FORBIDDEN",
                                "Опрацювати зміну джерела може лише здаючий лікар або уповноважена особа.");
                    }
                    if (!EDITABLE.contains(row.status())) {
                        throw new HandoverFailure(422, "DOCUMENT_LOCKED",
                                "Спочатку відкличте передачу або дочекайтеся повернення; зафіксована редакція незмінна.");
                    }
                    int changed = jdbc.update("UPDATE handover_source_changes SET status = ?, resolved_at = ?, "
                                    + "resolved_by = ?, reason = ? WHERE id = ? AND handover_id = ? AND revision = ? "
                                    + "AND status = 'PENDING'",
                            input.status(), Timestamp.from(clock.instant()), actor.id(), input.reason().trim(),
                            changeId, handoverId, input.revision());
                    if (changed != 1) {
                        throw new HandoverFailure(404, "NOT_FOUND", "Активну зміну джерела не знайдено.");
                    }
                    core.touchContent(handoverId);
                    return true;
                }, (row, event) -> audit.append("handover.source_change.resolve", actor,
                        HandoverService.handoverTarget(handoverId),
                        List.of(HandoverService.eventTarget(event),
                                new AuditEvent.AuditTarget("SourceChange", changeId.toString(), null))));
    }

    private List<Change> query(UUID handoverId, Integer revision) {
        String sql = "SELECT id, handover_id, revision, source_event_id, prescription_list_id, change_type, status, created_at, "
                + "resolved_at, resolved_by, reason FROM handover_source_changes WHERE handover_id = ?"
                + (revision == null ? "" : " AND revision = ?") + " ORDER BY created_at, id";
        Object[] params = revision == null ? new Object[] {handoverId} : new Object[] {handoverId, revision};
        return List.copyOf(jdbc.query(sql, (rs, index) -> new Change(rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class), rs.getInt(3), rs.getObject(4, UUID.class),
                rs.getObject(5, UUID.class), rs.getString(6), rs.getString(7),
                rs.getTimestamp(8).toInstant(), instant(rs.getTimestamp(9)),
                rs.getObject(10) == null ? null : rs.getLong(10), rs.getString(11)), params));
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private static String hash(Resolve input) {
        return hash(input.expectedVersion() + "\n" + input.revision() + "\n" + input.status() + "\n" + input.reason());
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
