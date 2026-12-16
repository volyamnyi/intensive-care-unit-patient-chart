package com.superhumans.audit;

import java.util.List;
import java.util.UUID;

/** Module-local transactional writer and relay cursor for one database outbox. */
public interface AuditOutboxStore extends AuditEventWriter {

    String module();

    default boolean requiresAtomicAppend() {
        return false;
    }

    List<ClaimedAuditEvent> claimBatch(int limit, int leaseSeconds);

    void markDelivered(UUID auditId, int attempts);

    void scheduleRetry(UUID auditId, int attempts, int maxAttempts, int delaySeconds, String errorCode);

    void markDead(UUID auditId, int attempts, String errorCode);

    long pendingCount();

    /**
     * Creation time of the oldest not-yet-delivered row, or empty when the
     * outbox is drained. Drives the relay-stall age gauge (F8 monitoring).
     */
    java.util.Optional<java.time.Instant> oldestPendingAt();

    /**
     * Deletes delivered transport copies older than {@code deliveredBefore} and
     * returns the number of removed rows. Retention iterates every registered
     * store, so a new module outbox is pruned without touching the scheduler.
     * PENDING/PROCESSING/DEAD rows are never deleted here.
     */
    int pruneDeliveredBefore(java.time.Instant deliveredBefore);

    /**
     * Not-yet-relayed events for one target, used by the scoped instance
     * history so a just-committed transfer is visible before the relay runs.
     * Implementations that are not durable outboxes may return an empty list.
     */
    default List<AuditEvent> findPendingByTarget(String targetType, String targetId, int limit) {
        return List.of();
    }

    record ClaimedAuditEvent(UUID auditId, String payload, String payloadHash, int attempts) {
    }
}
