package com.superhumans.audit;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Medication transport in the same SQL Server transaction as the clinical record. */
public final class SqlServerAuditOutboxStore implements AuditOutboxStore {
    private final DataSource source;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final AuditEventSerializer serializer;

    public SqlServerAuditOutboxStore(DataSource source, PlatformTransactionManager manager,
            AuditEventSerializer serializer) {
        this.source = source;
        this.jdbc = new JdbcTemplate(source);
        this.tx = new TransactionTemplate(manager);
        this.serializer = serializer;
    }

    @Override
    public String module() {
        return "medication";
    }

    @Override
    public boolean requiresAtomicAppend() {
        return true;
    }

    @Override
    public void append(AuditEvent event) {
        if (!module().equals(event.module())) {
            throw new IllegalArgumentException("Unexpected audit module");
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.hasResource(source)
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("Medication audit requires a bound writable transaction");
        }
        jdbc.update("INSERT llp.audit_outbox(audit_id,payload,payload_hash) VALUES (?,?,?)",
                event.auditId().toString(), serializer.serialize(event), serializer.sha256(event));
    }

    @Override
    public List<ClaimedAuditEvent> claimBatch(int limit, int leaseSeconds) {
        if (limit < 1 || leaseSeconds < 1) {
            throw new IllegalArgumentException("Positive batch size and lease required");
        }
        return tx.execute(status -> jdbc.query("""
                WITH due AS (
                    SELECT TOP (?) * FROM llp.audit_outbox WITH (UPDLOCK, READPAST, READCOMMITTEDLOCK)
                    WHERE (relay_status='PENDING' AND next_attempt_at <= CAST(SYSDATETIMEOFFSET() AS datetimeoffset(6)))
                       OR (relay_status='PROCESSING' AND lease_until < CAST(SYSDATETIMEOFFSET() AS datetimeoffset(6)))
                    ORDER BY created_at, audit_id
                )
                UPDATE due SET relay_status='PROCESSING', relay_attempts=relay_attempts+1,
                    lease_until=DATEADD(second, ?, SYSDATETIMEOFFSET())
                OUTPUT inserted.audit_id, inserted.payload, inserted.payload_hash, inserted.relay_attempts
                """, (rs, row) -> new ClaimedAuditEvent(UUID.fromString(rs.getString(1)),
                rs.getString(2), rs.getString(3), rs.getInt(4)), limit, leaseSeconds));
    }

    @Override
    public void markDelivered(UUID auditId, int attempts) {
        jdbc.update("""
                UPDATE llp.audit_outbox SET relay_status='DELIVERED', delivered_at=SYSDATETIMEOFFSET(),
                    lease_until=NULL, last_error_code=NULL
                WHERE audit_id=? AND relay_status='PROCESSING' AND relay_attempts=?
                """, auditId.toString(), attempts);
    }

    @Override
    public void scheduleRetry(UUID auditId, int attempts, int maxAttempts, int delaySeconds, String errorCode) {
        jdbc.update("""
                UPDATE llp.audit_outbox SET relay_status=?, next_attempt_at=DATEADD(second, ?, SYSDATETIMEOFFSET()),
                    lease_until=NULL, last_error_code=?
                WHERE audit_id=? AND relay_status='PROCESSING' AND relay_attempts=?
                """, attempts >= maxAttempts ? "DEAD" : "PENDING", delaySeconds,
                AuditOutboxJdbcStore.safeErrorCode(errorCode), auditId.toString(), attempts);
    }

    @Override
    public void markDead(UUID auditId, int attempts, String errorCode) {
        scheduleRetry(auditId, attempts, attempts, 0, errorCode);
    }

    @Override
    public long pendingCount() {
        return jdbc.queryForObject("""
                SELECT COUNT_BIG(*) FROM llp.audit_outbox WHERE relay_status IN ('PENDING','PROCESSING')
                """, Long.class);
    }

    @Override
    public Optional<Instant> oldestPendingAt() {
        return Optional.ofNullable(jdbc.queryForObject("""
                SELECT MIN(created_at) FROM llp.audit_outbox WHERE relay_status IN ('PENDING','PROCESSING')
                """, (rs, row) -> rs.getObject(1, OffsetDateTime.class))).map(OffsetDateTime::toInstant);
    }

    @Override
    public int pruneDeliveredBefore(Instant before) {
        return before == null ? 0 : jdbc.update("""
                DELETE FROM llp.audit_outbox WHERE relay_status='DELIVERED' AND delivered_at < ?
                """, before.atOffset(ZoneOffset.UTC));
    }

    @Override
    public List<AuditEvent> findPendingByTarget(String type, String id, int limit) {
        if (type == null || id == null || limit < 1) {
            return List.of();
        }
        return jdbc.query("""
                SELECT TOP (?) payload FROM llp.audit_outbox WHERE relay_status IN ('PENDING','PROCESSING')
                  AND JSON_VALUE(payload, '$.target.entityType')=?
                  AND JSON_VALUE(payload, '$.target.entityId')=?
                ORDER BY created_at DESC, audit_id
                """, (rs, row) -> serializer.deserialize(rs.getString(1)), limit, type, id);
    }
}
