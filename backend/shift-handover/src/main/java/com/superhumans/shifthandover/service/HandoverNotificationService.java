package com.superhumans.shifthandover.service;

import com.superhumans.audit.AuditEvent;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Local append-only notification outbox. Delivery is only recorded when a configured
 * transport actually confirms it; an unconfigured transport leaves rows PENDING.
 */
public final class HandoverNotificationService {
    public record Notification(UUID eventId, UUID handoverId, String status, String action, String reason,
            int attempts, Instant lastAttemptAt, String lastError, Instant deliveredAt) {}
    public record TransportStatus(String transport, boolean configured, long pending, long failed, long delivered) {}
    public record ProcessResult(boolean transportConfigured, int processed, int delivered, int failed) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final HandoverNotificationTransport transport;
    private final HandoverAudit audit;

    public HandoverNotificationService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            HandoverNotificationTransport transport, HandoverAudit audit) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.transport = transport;
        this.audit = audit;
    }

    public List<Notification> list(HandoverService.Actor actor, UUID handoverId) {
        return tx.execute(status -> {
            core.access(actor, core.row(handoverId, false));
            return query(handoverId);
        });
    }

    public TransportStatus status() {
        long pending = count("PENDING");
        long failed = count("FAILED");
        long delivered = count("DELIVERED");
        return new TransportStatus(transport.name(), transport.configured(), pending, failed, delivered);
    }

    public void retry(HandoverService.Actor actor, UUID handoverId, UUID eventId) {
        tx.execute(status -> {
            core.access(actor, core.row(handoverId, true));
            if (jdbc.queryForObject("SELECT COUNT(*) FROM handover_notifications n JOIN handover_events e ON e.id = n.event_id "
                    + "WHERE n.event_id = ? AND e.handover_id = ? AND n.status = 'FAILED' AND n.processing = FALSE", Integer.class, eventId, handoverId) == 0) {
                throw new HandoverFailure(404, "NOT_FOUND", "Повторюване сповіщення не знайдено.");
            }
            int changed = jdbc.update("UPDATE handover_notifications SET status = 'PENDING' WHERE event_id = ? AND processing = FALSE", eventId);
            if (changed == 1) {
                audit.append("handover.notification.retry", actor, HandoverService.handoverTarget(handoverId),
                        List.of(new AuditEvent.AuditTarget("Notification", eventId.toString(), null)));
            }
            return null;
        });
    }

    /**
     * Attempts pending rows through the configured transport. Without a transport this
     * returns zero processed rows and changes nothing — PENDING is the honest state.
     */
    public ProcessResult processPending(int limit) {
        if (limit < 1 || limit > 500) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Ліміт має бути від 1 до 500.");
        }
        if (!transport.configured()) {
            return new ProcessResult(false, 0, 0, 0);
        }
        int processed = 0;
        int delivered = 0;
        int failed = 0;
        for (UUID eventId : pendingIds(limit)) {
            if (!claim(eventId)) {
                continue;
            }
            processed++;
            var message = message(eventId);
            HandoverNotificationTransport.DeliveryResult result;
            try {
                result = transport.send(message);
            } catch (RuntimeException transportFailure) {
                result = HandoverNotificationTransport.DeliveryResult.failed("TRANSPORT_EXCEPTION");
            }
            if (result != null && result.delivered()) {
                delivered++;
                complete(eventId, "DELIVERED", null);
            } else {
                failed++;
                complete(eventId, "FAILED", result == null ? "TRANSPORT_NO_RESULT" : result.errorCode());
            }
        }
        return new ProcessResult(true, processed, delivered, failed);
    }

    private List<UUID> pendingIds(int limit) {
        return jdbc.query("SELECT event_id FROM handover_notifications WHERE status = 'PENDING' AND processing = FALSE "
                + "ORDER BY event_id LIMIT ?", (rs, index) -> rs.getObject(1, UUID.class), limit);
    }

    /** The claim is an honest attempt marker, not a delivery claim. */
    private boolean claim(UUID eventId) {
        int updated = jdbc.update("UPDATE handover_notifications SET processing = TRUE, attempts = attempts + 1, last_attempt_at = ? "
                + "WHERE event_id = ? AND status = 'PENDING' AND processing = FALSE", Timestamp.from(clock.instant()), eventId);
        return updated == 1;
    }

    private void complete(UUID eventId, String status, String errorCode) {
        if ("DELIVERED".equals(status)) {
            jdbc.update("UPDATE handover_notifications SET processing = FALSE, status = 'DELIVERED', last_error = NULL, delivered_at = ? "
                    + "WHERE event_id = ?", Timestamp.from(clock.instant()), eventId);
        } else {
            jdbc.update("UPDATE handover_notifications SET processing = FALSE, status = 'FAILED', last_error = ? WHERE event_id = ?",
                    errorCode != null && errorCode.matches("[A-Z][A-Z0-9_]{0,99}") ? errorCode : "TRANSPORT_FAILED", eventId);
        }
    }

    private HandoverNotificationTransport.Message message(UUID eventId) {
        return jdbc.query("SELECT e.handover_id, e.action, e.reason FROM handover_notifications n "
                + "JOIN handover_events e ON e.id = n.event_id WHERE n.event_id = ?",
                (rs, index) -> new HandoverNotificationTransport.Message(eventId, rs.getObject(1, UUID.class),
                        rs.getString(2), rs.getString(3)), eventId).getFirst();
    }

    private List<Notification> query(UUID handoverId) {
        return jdbc.query("SELECT n.event_id, e.handover_id, n.status, e.action, e.reason, n.attempts, "
                        + "n.last_attempt_at, n.last_error, n.delivered_at FROM handover_notifications n "
                        + "JOIN handover_events e ON e.id = n.event_id WHERE e.handover_id = ? ORDER BY e.occurred_at, n.event_id",
                (rs, index) -> new Notification(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getInt(6), instant(rs.getTimestamp(7)), rs.getString(8),
                        instant(rs.getTimestamp(9))), handoverId);
    }

    private long count(String status) {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM handover_notifications WHERE status = ?", Long.class, status);
        return value == null ? 0 : value;
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
