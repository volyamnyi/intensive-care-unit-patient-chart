package com.superhumans.shifthandover.service;

import com.superhumans.entity.core.PermissionCodes;
import com.superhumans.entity.core.UserRole;
import com.superhumans.service.PermissionService;
import com.superhumans.shifthandover.domain.AdministrativeConfirmationPolicy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Bootstrap authority is administrative, not permission to perform clinical confirmations. */
public final class HandoverAuthorityService {
    public record Result(UUID id, int version) {}
    public record Membership(UUID departmentId, long userId, boolean active, boolean managesAssignments, int version) {}
    public record Grant(UUID id, long userId, UUID departmentId, Instant validFrom, Instant validUntil,
            Instant revokedAt, int version) {}
    public record MemberChange(UUID requestKey, int expectedVersion, boolean active, boolean managesAssignments, String reason) {}
    public record GrantCreate(UUID requestKey, long userId, UUID departmentId, Instant validFrom, Instant validUntil, String reason) {}
    public record Revoke(UUID requestKey, int expectedVersion, String reason) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final HandoverUserContext users;
    private final AdministrativeGrantService grants;
    private final PermissionService permissions;

    public HandoverAuthorityService(JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            HandoverUserContext users, AdministrativeGrantService grants) {
        this(jdbc, tx, clock, users, grants, null);
    }

    public HandoverAuthorityService(JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            HandoverUserContext users, AdministrativeGrantService grants, PermissionService permissions) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.users = users;
        this.grants = grants;
        this.permissions = permissions;
    }

    public Membership membership(HandoverService.Actor actor, UUID department, long userId) {
        admin(actor, PermissionCodes.HANDOVER_MEMBER_MANAGE);
        return member(department, userId, false).stream().findFirst()
                .orElseThrow(() -> failure(404, "NOT_FOUND", "Повноваження не знайдено."));
    }

    public List<Membership> members(HandoverService.Actor actor, UUID department) {
        admin(actor, PermissionCodes.HANDOVER_MEMBER_MANAGE);
        if (department == null) {
            throw failure(400, "VALIDATION_ERROR", "Вкажіть відділення.");
        }
        return jdbc.query("SELECT department_id, user_id, active, manages_assignments, version "
                        + "FROM handover_department_members WHERE department_id = ? ORDER BY user_id",
                (rs, index) -> new Membership(rs.getObject(1, UUID.class), rs.getLong(2),
                        rs.getBoolean(3), rs.getBoolean(4), rs.getInt(5)), department);
    }

    public Grant grant(HandoverService.Actor actor, UUID id) {
        admin(actor, null);
        return jdbc.query("SELECT id, user_id, department_id, valid_from, valid_until, revoked_at, version "
                        + "FROM handover_administrative_grants WHERE id = ?",
                (rs, index) -> new Grant(rs.getObject(1, UUID.class), rs.getLong(2), rs.getObject(3, UUID.class),
                        rs.getTimestamp(4).toInstant(), rs.getTimestamp(5).toInstant(),
                        rs.getTimestamp(6) == null ? null : rs.getTimestamp(6).toInstant(), rs.getInt(7)), id)
                .stream().findFirst().orElseThrow(() -> failure(404, "NOT_FOUND", "Дозвіл не знайдено."));
    }

    public Result changeMember(HandoverService.Actor actor, UUID department, long userId, MemberChange change) {
        admin(actor, PermissionCodes.HANDOVER_MEMBER_MANAGE);
        reason(change.reason());
        if (department == null || userId <= 0 || change.expectedVersion() < -1
                || (!change.active() && change.managesAssignments())) {
            throw failure(400, "VALIDATION_ERROR", "Некоректні параметри повноваження.");
        }
        return command(actor, change.requestKey(), fingerprint("MEMBER", department, userId,
                change.expectedVersion(), change.active(), change.managesAssignments(), change.reason()), () -> {
            List<Membership> old = member(department, userId, true);
            if (change.active()) {
                users.requireUserRole(userId, Set.of("DOCTOR", "HEAD_OF_DEPARTMENT", "ADMINISTRATOR"));
            } else if (old.isEmpty()) {
                throw failure(422, "BUSINESS_RULE", "Немає повноваження для відкликання.");
            }
            if ((old.isEmpty() && change.expectedVersion() != -1)
                    || (!old.isEmpty() && old.getFirst().version() != change.expectedVersion())) {
                throw conflict();
            }
            int version = old.isEmpty() ? 0 : old.getFirst().version() + 1;
            if (old.isEmpty()) {
                jdbc.update("INSERT INTO handover_department_members "
                        + "(department_id, user_id, active, manages_assignments, version) VALUES (?, ?, ?, ?, ?)",
                        department, userId, change.active(), change.managesAssignments(), version);
            } else {
                jdbc.update("UPDATE handover_department_members SET active = ?, manages_assignments = ?, version = ? "
                                + "WHERE department_id = ? AND user_id = ? AND version = ?",
                        change.active(), change.managesAssignments(), version, department, userId, change.expectedVersion());
            }
            jdbc.update("INSERT INTO handover_membership_audit (id, department_id, user_id, actor_id, previous_active, "
                            + "previous_manages, active, manages_assignments, version, reason, occurred_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID(), department, userId, actor.id(),
                    old.isEmpty() ? null : old.getFirst().active(),
                    old.isEmpty() ? null : old.getFirst().managesAssignments(), change.active(),
                    change.managesAssignments(), version, change.reason().trim(), Timestamp.from(clock.instant()));
            return new Result(department, version);
        });
    }

    public Result createGrant(HandoverService.Actor actor, GrantCreate create) {
        admin(actor, null);
        reason(create.reason());
        if (create.departmentId() == null || create.validFrom() == null || create.validUntil() == null
                || !create.validUntil().isAfter(create.validFrom())) {
            throw failure(400, "VALIDATION_ERROR", "Вкажіть чинний інтервал дозволу.");
        }
        return command(actor, create.requestKey(), fingerprint("GRANT", create.userId(), create.departmentId(),
                create.validFrom(), create.validUntil(), create.reason()), () -> {
            if (!create.validUntil().isAfter(clock.instant())) {
                throw failure(400, "VALIDATION_ERROR", "Інтервал дозволу вже завершився.");
            }
            String targetRole = users.requireUserRole(create.userId(), Set.of("HEAD_OF_DEPARTMENT", "ADMINISTRATOR"));
            if ("HEAD_OF_DEPARTMENT".equals(targetRole)
                    && member(create.departmentId(), create.userId(), true).stream().noneMatch(Membership::active)) {
                throw failure(422, "BUSINESS_RULE", "Завідувач має належати до цього відділення.");
            }
            UUID id = grants.grant(actor.id(), AdministrativeConfirmationPolicy.Role.ADMINISTRATOR,
                    create.userId(), create.departmentId(), create.validFrom(), create.validUntil(), create.reason());
            return new Result(id, 0);
        });
    }

    public Result revokeGrant(HandoverService.Actor actor, UUID id, Revoke revoke) {
        admin(actor, null);
        reason(revoke.reason());
        if (id == null || revoke.expectedVersion() < 0) {
            throw failure(400, "VALIDATION_ERROR", "Некоректна версія дозволу.");
        }
        return command(actor, revoke.requestKey(), fingerprint("REVOKE", id, revoke.expectedVersion(), revoke.reason()), () -> {
            var versions = jdbc.query("SELECT version FROM handover_administrative_grants "
                    + "WHERE id = ? AND revoked_at IS NULL FOR UPDATE", (rs, index) -> rs.getInt(1), id);
            if (versions.isEmpty() || versions.getFirst() != revoke.expectedVersion()) {
                throw conflict();
            }
            grants.revoke(actor.id(), AdministrativeConfirmationPolicy.Role.ADMINISTRATOR,
                    id, revoke.expectedVersion(), revoke.reason());
            return new Result(id, revoke.expectedVersion() + 1);
        });
    }

    private List<Membership> member(UUID department, long userId, boolean lock) {
        return jdbc.query("SELECT active, manages_assignments, version FROM handover_department_members "
                        + "WHERE department_id = ? AND user_id = ?" + (lock ? " FOR UPDATE" : ""),
                (rs, index) -> new Membership(department, userId, rs.getBoolean(1), rs.getBoolean(2), rs.getInt(3)),
                department, userId);
    }

    private Result command(HandoverService.Actor actor, UUID key, String hash, Supplier<Result> mutation) {
        if (key == null) {
            throw failure(400, "VALIDATION_ERROR", "Потрібен ключ запиту.");
        }
        try {
            return tx.execute(status -> {
                Result previous = replay(actor.id(), key, hash);
                if (previous != null) {
                    return previous;
                }
                Result result = mutation.get();
                jdbc.update("INSERT INTO handover_authority_commands "
                        + "(actor_id, request_key, payload_hash, result_id, result_version) VALUES (?, ?, ?, ?, ?)",
                        actor.id(), key, hash, result.id(), result.version());
                return result;
            });
        } catch (DuplicateKeyException race) {
            // Losing transaction rolled back completely; a concurrent winner may have committed the same command.
            Result previous = replay(actor.id(), key, hash);
            if (previous != null) {
                return previous;
            }
            throw conflict();
        } catch (HandoverFailure race) {
            if ("VERSION_CONFLICT".equals(race.code())) {
                Result previous = replay(actor.id(), key, hash);
                if (previous != null) {
                    return previous;
                }
            }
            throw race;
        }
    }

    private Result replay(long actorId, UUID key, String hash) {
        return jdbc.query("SELECT payload_hash, result_id, result_version FROM handover_authority_commands "
                        + "WHERE actor_id = ? AND request_key = ?", (rs, index) -> {
                            if (!hash.equals(rs.getString(1))) {
                                throw failure(409, "IDEMPOTENCY_CONFLICT", "Ключ запиту вже використано з іншим вмістом.");
                            }
                            return new Result(rs.getObject(2, UUID.class), rs.getInt(3));
                        }, actorId, key).stream().findFirst().orElse(null);
    }

    private static String fingerprint(Object... fields) {
        StringBuilder encoded = new StringBuilder();
        for (Object field : fields) {
            String value = String.valueOf(field);
            encoded.append(value.length()).append(':').append(value);
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(encoded.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private void admin(HandoverService.Actor actor, String permissionCode) {
        if (actor == null || actor.id() <= 0) {
            throw failure(403, "FORBIDDEN", "Керування повноваженнями доступне лише уповноваженому користувачу.");
        }
        if ("ADMINISTRATOR".equals(actor.role())) {
            return;
        }
        if (permissionCode != null && permissions != null
                && permissions.hasForRole(UserRole.valueOf(actor.role()), permissionCode)) {
            return;
        }
        throw failure(403, "FORBIDDEN", "Керування повноваженнями доступне лише уповноваженому користувачу.");
    }

    private static void reason(String value) {
        if (value == null || value.isBlank() || value.trim().length() > 500) {
            throw failure(400, "VALIDATION_ERROR", "Вкажіть причину до 500 символів.");
        }
    }

    private static HandoverFailure conflict() {
        return failure(409, "VERSION_CONFLICT", "Повноваження змінилися. Оновіть дані.");
    }

    private static HandoverFailure failure(int status, String code, String message) {
        return new HandoverFailure(status, code, message);
    }
}
