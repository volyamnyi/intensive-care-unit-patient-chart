package com.superhumans.shifthandover.service;

import com.superhumans.shifthandover.domain.AdministrativeConfirmationPolicy;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Local database authority lifecycle. Actor role must be resolved server-side.
 * Intentionally not exposed as HTTP until core-user/scope validation is integrated.
 */
public final class AdministrativeGrantService {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public AdministrativeGrantService(JdbcTemplate jdbc, TransactionTemplate transaction, Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.transaction = Objects.requireNonNull(transaction);
        this.clock = Objects.requireNonNull(clock);
    }

    public UUID grant(long administratorId, AdministrativeConfirmationPolicy.Role actorRole,
            long userId, UUID departmentId, Instant from, Instant until, String reason) {
        requireAdministrator(administratorId, actorRole);
        String explanation = requireReason(reason);
        new AdministrativeConfirmationPolicy.Grant(userId, departmentId, from, until, false);
        Instant now = clock.instant();
        if (!until.isAfter(now)) {
            throw new IllegalArgumentException("Grant must not already be expired");
        }
        UUID id = UUID.randomUUID();
        transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO handover_administrative_grants "
                    + "(id, user_id, department_id, valid_from, valid_until, granted_by, grant_reason, granted_at)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?, ?)", id, userId, departmentId,
                    Timestamp.from(from), Timestamp.from(until), administratorId, explanation, Timestamp.from(now));
            audit(id, administratorId, "GRANTED", explanation, now);
        });
        return id;
    }

    /** Expected version makes concurrent/double revocation explicit, never a silent success. */
    public void revoke(long administratorId, AdministrativeConfirmationPolicy.Role actorRole,
            UUID grantId, int expectedVersion, String reason) {
        requireAdministrator(administratorId, actorRole);
        Objects.requireNonNull(grantId);
        if (expectedVersion < 0) {
            throw new IllegalArgumentException("Invalid expected version");
        }
        String explanation = requireReason(reason);
        Instant now = clock.instant();
        transaction.executeWithoutResult(status -> {
            int changed = jdbc.update("UPDATE handover_administrative_grants "
                    + "SET revoked_at = ?, revoked_by = ?, revocation_reason = ?, version = version + 1 "
                    + "WHERE id = ? AND version = ? AND revoked_at IS NULL",
                    Timestamp.from(now), administratorId, explanation, grantId, expectedVersion);
            if (changed != 1) {
                throw new IllegalStateException("Grant missing, revoked or version conflict");
            }
            audit(grantId, administratorId, "REVOKED", explanation, now);
        });
    }

    public boolean permits(long actorId, AdministrativeConfirmationPolicy.Role role,
            UUID departmentId, UUID headDepartmentId) {
        if (actorId <= 0 || departmentId == null) {
            return false;
        }
        Instant now = clock.instant();
        return jdbc.query("SELECT user_id, department_id, valid_from, valid_until, revoked_at "
                        + "FROM handover_administrative_grants "
                        + "WHERE user_id = ? AND department_id = ? AND revoked_at IS NULL",
                (rs, index) -> new AdministrativeConfirmationPolicy.Grant(rs.getLong("user_id"),
                        rs.getObject("department_id", UUID.class),
                        rs.getTimestamp("valid_from").toInstant(),
                        rs.getTimestamp("valid_until").toInstant(), rs.getTimestamp("revoked_at") != null),
                actorId, departmentId).stream().anyMatch(grant ->
                        AdministrativeConfirmationPolicy.permits(actorId, role, departmentId,
                                headDepartmentId, grant, now));
    }

    private void audit(UUID id, long actorId, String action, String reason, Instant now) {
        jdbc.update("INSERT INTO handover_authority_audit "
                + "(id, grant_id, actor_id, action, reason, occurred_at) VALUES (?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), id, actorId, action, reason, Timestamp.from(now));
    }

    private static String requireReason(String reason) {
        if (reason == null || reason.isBlank() || reason.trim().length() > 500) {
            throw new IllegalArgumentException("Reason required, maximum 500 characters");
        }
        return reason.trim();
    }

    private static void requireAdministrator(long actorId, AdministrativeConfirmationPolicy.Role role) {
        if (actorId <= 0 || role != AdministrativeConfirmationPolicy.Role.ADMINISTRATOR) {
            throw new SecurityException("Only a system administrator may manage personal grants");
        }
    }
}
