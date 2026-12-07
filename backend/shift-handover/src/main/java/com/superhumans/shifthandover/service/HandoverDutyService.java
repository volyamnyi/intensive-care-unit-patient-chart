package com.superhumans.shifthandover.service;

import com.superhumans.shifthandover.domain.DailyShift;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Personal duty confirmation for one side of one shift date.
 *
 * <p>Owner decisions Р-02/Р-02а/Р-03/Р-04/Р-05 (#505): the calendar cells confirm only
 * the personal duty fact, deliberately separate from the clinical handover package. A doctor
 * confirms their own side with a click; no prior assignment is required, only inside
 * 08:30–09:30 local time, and nobody can sign in someone else's name. Only a head of
 * department may cancel a confirmation; the original evidence is kept forever.
 * Accounts whose login or full name contains {@code test} are exempt from the time window so a
 * demonstration account can prove both sides at any hour; the bypass is decided on the server.
 */
public final class HandoverDutyService {
    public static final String OUTGOING = "OUTGOING";
    public static final String INCOMING = "INCOMING";
    private static final List<String> SIDES = List.of(OUTGOING, INCOMING);

    public record Confirm(UUID requestKey, int expectedVersion) {}
    public record Correction(UUID requestKey, int expectedVersion, String reason) {}
    public record Confirmation(UUID departmentId, LocalDate date, String side, long actorId, String actorRole,
            Instant confirmedAt, int version, boolean active, Long correctedBy, Instant correctedAt,
            String correctionReason) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Predicate<Long> testUser;
    private final HandoverAudit audit;

    public HandoverDutyService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            Predicate<Long> testUser, HandoverAudit audit) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.testUser = testUser;
        this.audit = audit;
    }

    public Confirmation confirm(HandoverService.Actor actor, UUID departmentId, LocalDate date, String side,
            Confirm input) {
        String normalized = validateTarget(actor, departmentId, date, side);
        if (input == null || input.requestKey() == null || input.expectedVersion() < 0) {
            throw new HandoverFailure(400, "VALIDATION_ERROR",
                    "Потрібні ключ запиту та очікувана версія підтвердження.");
        }
        String fingerprint = hash("CONFIRM", departmentId, date, normalized, actor.id(),
                input.expectedVersion());
        return tx.execute(status -> {
            requireMappedDepartment(departmentId);
            requireClinical(actor);
            if (!testUser.test(actor.id()) && !new DailyShift(date).acceptsConfirmationAt(clock.instant())) {
                throw new HandoverFailure(422, "DUTY_CONFIRMATION_WINDOW",
                        "Підтвердити зміну можна лише з 08:30 до 09:30 дати зміни.");
            }
            if (replay(actor, input.requestKey(), fingerprint)) {
                return state(departmentId, date, normalized);
            }
            DutyRow current = lockState(departmentId, date, normalized);
            if ((current == null && input.expectedVersion() != 0)
                    || (current != null && current.version() != input.expectedVersion())) {
                throw new HandoverFailure(409, "VERSION_CONFLICT",
                        "Підтвердження змінилося. Оновіть дані.");
            }
            DutyRow otherSide = readState(departmentId, date,
                    INCOMING.equals(normalized) ? OUTGOING : INCOMING);
            if (otherSide != null && otherSide.active() && otherSide.actorId() == actor.id()) {
                throw new HandoverFailure(409, "SAME_ACTOR_OTHER_SIDE",
                        "Ви вже підтвердили іншу сторону цієї зміни.");
            }
            if (current != null && current.active() && current.actorId() == actor.id()) {
                return current.confirmation(departmentId, date, normalized);
            }
            // A signature left by another doctor is stale; the current signer supersedes it
            // explicitly and both events stay on record.
            if (INCOMING.equals(normalized)) {
                DutyRow outgoing = lockState(departmentId, date, OUTGOING);
                if (outgoing == null || !outgoing.active()) {
                    throw new HandoverFailure(422, "DUTY_SUBMIT_REQUIRED",
                            "Спочатку підтвердьте здачу зміни.");
                }
            }
            Instant now = clock.instant();
            int version = current == null ? 1 : current.version() + 1;
            if (current == null) {
                jdbc.update("INSERT INTO handover_duty_confirmations (department_id, incoming_date, side, "
                                + "actor_id, actor_role, confirmed_at, version, active) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, TRUE)",
                        departmentId, date, normalized, actor.id(), actor.role(), Timestamp.from(now), version);
            } else {
                jdbc.update("UPDATE handover_duty_confirmations SET actor_id = ?, actor_role = ?, "
                                + "confirmed_at = ?, version = ?, active = TRUE, corrected_at = NULL, "
                                + "corrected_by = NULL, correction_reason = NULL "
                                + "WHERE department_id = ? AND incoming_date = ? AND side = ?",
                        actor.id(), actor.role(), Timestamp.from(now), version,
                        departmentId, date, normalized);
            }
            UUID evidenceId = appendEvent(departmentId, date, normalized, "CONFIRM", actor, now,
                    input.requestKey(), fingerprint, null);
            // Mandatory audit: a local outbox failure aborts the whole confirmation.
            audit.dutyConfirmed(actor, departmentId, date, normalized, evidenceId);
            return new Confirmation(departmentId, date, normalized, actor.id(), actor.role(), now,
                    version, true, null, null, null);
        });
    }

    public Confirmation correct(HandoverService.Actor actor, UUID departmentId, LocalDate date, String side,
            Correction input) {
        String normalized = validateTarget(actor, departmentId, date, side);
        if (input == null || input.requestKey() == null || input.expectedVersion() < 1
                || input.reason() == null || input.reason().isBlank() || input.reason().length() > 500) {
            throw new HandoverFailure(400, "VALIDATION_ERROR",
                    "Потрібні ключ запиту, очікувана версія та причина виправлення.");
        }
        String reason = input.reason().trim();
        String fingerprint = hash("CORRECT", departmentId, date, normalized, actor.id(),
                input.expectedVersion(), reason);
        return tx.execute(status -> {
            requireMappedDepartment(departmentId);
            requireCorrectionAuthority(actor);
            if (replay(actor, input.requestKey(), fingerprint)) {
                return state(departmentId, date, normalized);
            }
            DutyRow current = lockState(departmentId, date, normalized);
            if (current == null || !current.active()) {
                throw new HandoverFailure(422, "DUTY_NOT_CONFIRMED",
                        "Немає активного підтвердження, яке можна виправити.");
            }
            if (current.version() != input.expectedVersion()) {
                throw new HandoverFailure(409, "VERSION_CONFLICT",
                        "Підтвердження змінилося. Оновіть дані.");
            }
            Instant now = clock.instant();
            int version = current.version() + 1;
            jdbc.update("UPDATE handover_duty_confirmations SET active = FALSE, version = ?, "
                            + "corrected_at = ?, corrected_by = ?, correction_reason = ? "
                            + "WHERE department_id = ? AND incoming_date = ? AND side = ?",
                    version, Timestamp.from(now), actor.id(), reason,
                    departmentId, date, normalized);
            UUID evidenceId = appendEvent(departmentId, date, normalized, "CORRECT", actor, now,
                    input.requestKey(), fingerprint, reason);
            audit.append("handover.duty.correct", actor,
                    new com.superhumans.audit.AuditEvent.AuditTarget("HandoverDuty", departmentId.toString(),
                            date + "/" + normalized),
                    List.of(new com.superhumans.audit.AuditEvent.AuditTarget(
                            "HandoverDutyEvent", evidenceId.toString(), null)));
            return new Confirmation(departmentId, date, normalized, current.actorId(), current.actorRole(),
                    current.confirmedAt(), version, false, actor.id(), now, reason);
        });
    }

    /** True only when this actor personally confirmed the incoming side of the current shift. */
    public boolean personallyAccepted(HandoverService.Actor actor, UUID departmentId, Instant eventTime) {
        if (actor == null || departmentId == null || eventTime == null) {
            return false;
        }
        LocalDate date = DailyShift.containing(eventTime).date();
        var rows = jdbc.query("SELECT actor_id FROM handover_duty_confirmations "
                        + "WHERE department_id = ? AND incoming_date = ? AND side = 'INCOMING' AND active = TRUE",
                (rs, index) -> rs.getLong(1), departmentId, date);
        return !rows.isEmpty() && rows.getFirst() == actor.id();
    }

    public Confirmation state(UUID departmentId, LocalDate date, String side) {
        String normalized = normalizeSide(side);
        var rows = jdbc.query("SELECT actor_id, actor_role, confirmed_at, version, active, corrected_by, "
                        + "corrected_at, correction_reason FROM handover_duty_confirmations "
                        + "WHERE department_id = ? AND incoming_date = ? AND side = ?",
                (rs, index) -> new DutyRow(rs.getLong(1), rs.getString(2), rs.getTimestamp(3).toInstant(),
                        rs.getInt(4), rs.getBoolean(5), rs.getObject(6, Long.class),
                        rs.getTimestamp(7) == null ? null : rs.getTimestamp(7).toInstant(),
                        rs.getString(8)), departmentId, date, normalized);
        if (rows.isEmpty()) {
            throw new HandoverFailure(404, "NOT_FOUND", "Підтвердження не знайдено.");
        }
        return rows.getFirst().confirmation(departmentId, date, normalized);
    }

    private void requireClinical(HandoverService.Actor actor) {
        if (actor == null || !List.of("DOCTOR", "HEAD_OF_DEPARTMENT").contains(actor.role())) {
            throw new HandoverFailure(403, "FORBIDDEN",
                    "Підтвердження зміни доступне лише лікарю або завідувачу відділення.");
        }
    }

    private void requireCorrectionAuthority(HandoverService.Actor actor) {
        if (!"HEAD_OF_DEPARTMENT".equals(actor.role())) {
            throw new HandoverFailure(403, "FORBIDDEN",
                    "Скасувати підтвердження може лише завідувач відділення.");
        }
    }

    private DutyRow lockState(UUID departmentId, LocalDate date, String side) {
        var rows = jdbc.query("SELECT actor_id, actor_role, confirmed_at, version, active, corrected_by, "
                        + "corrected_at, correction_reason FROM handover_duty_confirmations "
                        + "WHERE department_id = ? AND incoming_date = ? AND side = ? FOR UPDATE",
                (rs, index) -> new DutyRow(rs.getLong(1), rs.getString(2), rs.getTimestamp(3).toInstant(),
                        rs.getInt(4), rs.getBoolean(5), rs.getObject(6, Long.class),
                        rs.getTimestamp(7) == null ? null : rs.getTimestamp(7).toInstant(),
                        rs.getString(8)), departmentId, date, side);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private DutyRow readState(UUID departmentId, LocalDate date, String side) {
        var rows = jdbc.query("SELECT actor_id, actor_role, confirmed_at, version, active, corrected_by, "
                        + "corrected_at, correction_reason FROM handover_duty_confirmations "
                        + "WHERE department_id = ? AND incoming_date = ? AND side = ?",
                (rs, index) -> new DutyRow(rs.getLong(1), rs.getString(2), rs.getTimestamp(3).toInstant(),
                        rs.getInt(4), rs.getBoolean(5), rs.getObject(6, Long.class),
                        rs.getTimestamp(7) == null ? null : rs.getTimestamp(7).toInstant(),
                        rs.getString(8)), departmentId, date, side);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** Exact request replay returns the current projection without a second event. */
    private boolean replay(HandoverService.Actor actor, UUID requestKey, String fingerprint) {
        var rows = jdbc.query("SELECT payload_hash FROM handover_duty_events "
                        + "WHERE actor_id = ? AND request_key = ?",
                (rs, index) -> rs.getString(1), actor.id(), requestKey);
        if (rows.isEmpty()) {
            return false;
        }
        if (!fingerprint.equals(rows.getFirst())) {
            throw new HandoverFailure(409, "IDEMPOTENCY_CONFLICT",
                    "Ключ запиту вже використано з іншим вмістом.");
        }
        return true;
    }

    private UUID appendEvent(UUID departmentId, LocalDate date, String side, String type,
            HandoverService.Actor actor, Instant occurredAt, UUID requestKey, String fingerprint, String reason) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO handover_duty_events (id, department_id, incoming_date, side, event_type, "
                        + "actor_id, actor_role, request_key, payload_hash, occurred_at, reason) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, departmentId, date, side, type, actor.id(), actor.role(),
                requestKey, fingerprint, Timestamp.from(occurredAt), reason);
        return id;
    }

    private void requireMappedDepartment(UUID departmentId) {
        Integer mapped = jdbc.queryForObject("SELECT COUNT(*) FROM handover_departments "
                + "WHERE department_id = ? AND mis_department_id IS NOT NULL", Integer.class, departmentId);
        if (mapped == null || mapped == 0) {
            throw new HandoverFailure(404, "NOT_FOUND", "Відділення недоступне.");
        }
    }

    private static String validateTarget(HandoverService.Actor actor, UUID departmentId, LocalDate date,
            String side) {
        if (actor == null || departmentId == null || date == null) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Потрібні відділення та дата зміни.");
        }
        return normalizeSide(side);
    }

    private static String normalizeSide(String side) {
        if (side == null) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Вкажіть сторону зміни.");
        }
        String normalized = side.trim().toUpperCase(java.util.Locale.ROOT);
        if (!SIDES.contains(normalized)) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Невідома сторона зміни.");
        }
        return normalized;
    }

    private static String hash(Object... values) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (Object value : values) {
                digest.update((value == null ? "" : value.toString()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private record DutyRow(long actorId, String actorRole, Instant confirmedAt, int version, boolean active,
            Long correctedBy, Instant correctedAt, String correctionReason) {
        Confirmation confirmation(UUID departmentId, LocalDate date, String side) {
            return new Confirmation(departmentId, date, side, actorId, actorRole, confirmedAt, version,
                    active, correctedBy, correctedAt, correctionReason);
        }
    }
}