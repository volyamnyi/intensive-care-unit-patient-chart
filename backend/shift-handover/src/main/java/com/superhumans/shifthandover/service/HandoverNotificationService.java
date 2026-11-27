package com.superhumans.shifthandover.service;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Read/retry local outbox only; no external delivery claim. */
public final class HandoverNotificationService {
    public record Notification(UUID eventId, UUID handoverId, String status, String action, String reason) {}
    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public HandoverNotificationService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    public List<Notification> list(HandoverService.Actor actor, UUID handoverId) {
        return tx.execute(status -> {
            core.access(actor, core.row(handoverId, false));
            return jdbc.query("SELECT n.event_id, e.handover_id, n.status, e.action, e.reason FROM handover_notifications n "
                            + "JOIN handover_events e ON e.id = n.event_id WHERE e.handover_id = ? ORDER BY e.occurred_at, n.event_id",
                    (rs, index) -> new Notification(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                            rs.getString(4), rs.getString(5)), handoverId);
        });
    }

    public void retry(HandoverService.Actor actor, UUID handoverId, UUID eventId) {
        tx.execute(status -> {
            core.access(actor, core.row(handoverId, true));
            if (jdbc.queryForObject("SELECT COUNT(*) FROM handover_notifications n JOIN handover_events e ON e.id = n.event_id "
                    + "WHERE n.event_id = ? AND e.handover_id = ? AND n.status <> 'DELIVERED'", Integer.class, eventId, handoverId) == 0) {
                throw new HandoverFailure(404, "NOT_FOUND", "Retryable notification not found.");
            }
            jdbc.update("UPDATE handover_notifications SET status = 'PENDING' WHERE event_id = ?", eventId);
            return null;
        });
    }
}
