package com.superhumans.shifthandover.service;

import com.superhumans.audit.AuditEvent;
import com.superhumans.mis.MisService;
import com.superhumans.mis.dto.PatientDTO;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Patient-scoped PPR registry, immutable history and the single transactional command.
 *
 * <p>Owner decisions Р-03/Р-05/Р-05а/Р-06/Р-08 (#505): the flag belongs to a verified
 * patient inside a department, lives until an explicit clear, and may be changed only by
 * the doctor who personally accepted the current shift or by a head of department. The
 * command is one transaction: state, old/new history and the request receipt succeed or
 * roll back together.
 */
public final class HandoverPatientPprService {
    public static final int MAX_BATCH = 500;
    public static final String ROLE_BLOCKED = "ROLE";
    public static final String NOT_MEMBER = "NOT_MEMBER";
    public static final String NOT_ON_DUTY = "NOT_ON_DUTY";

    public record State(UUID departmentId, long patientId, boolean active, String comment, long version,
            long lastActorId, String lastActorRole, Instant lastChangedAt) {}

    public record Event(UUID id, UUID departmentId, long patientId, long version, String eventType,
            boolean oldActive, boolean newActive, String oldComment, String newComment,
            long actorId, String actorRole, Instant occurredAt) {}

    public record Change(String action, String comment, int expectedVersion, UUID requestKey) {}

    public record Roster(UUID departmentId, boolean canChangePpr, String blockedReason, List<State> states) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final HandoverDutyService duty;
    private final MisService mis;
    private final Clock clock;
    private final HandoverAudit audit;

    public HandoverPatientPprService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx,
            HandoverAudit audit) {
        this(core, jdbc, tx, null, null, Clock.systemUTC(), audit);
    }

    public HandoverPatientPprService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx,
            HandoverDutyService duty, MisService mis, Clock clock, HandoverAudit audit) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.duty = duty;
        this.mis = mis;
        this.clock = clock;
        this.audit = audit;
    }

    /** Batch read for the roster; unknown patients are omitted, never synthesized as "not PPR". */
    public List<State> states(HandoverService.Actor actor, UUID departmentId, Collection<Long> patientIds) {
        requireTarget(actor, departmentId);
        List<Long> ids = validatedIds(patientIds);
        return tx.execute(status -> {
            requireAccess(actor, departmentId);
            return ids.isEmpty() ? List.of() : loadStates(departmentId, ids);
        });
    }

    /** Roster projection with the caller's write capability; an unavailable capability is explicit. */
    public Roster roster(HandoverService.Actor actor, UUID departmentId, Collection<Long> patientIds) {
        requireTarget(actor, departmentId);
        List<Long> ids = validatedIds(patientIds);
        return tx.execute(status -> {
            requireAccess(actor, departmentId);
            String blocked = blockedReason(actor, departmentId, clock.instant());
            return new Roster(departmentId, blocked == null, blocked,
                    ids.isEmpty() ? List.of() : loadStates(departmentId, ids));
        });
    }

    /** Full append-only history of one patient, oldest first; an empty list means "no decisions". */
    public List<Event> history(HandoverService.Actor actor, UUID departmentId, long patientId) {
        requireTarget(actor, departmentId);
        if (patientId <= 0) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректний ідентифікатор пацієнта.");
        }
        return tx.execute(status -> {
            requireAccess(actor, departmentId);
            return List.copyOf(jdbc.query("SELECT id, department_id, patient_id, version, event_type, old_active, "
                            + "new_active, old_comment, new_comment, actor_id, actor_role, occurred_at "
                            + "FROM patient_ppr_events WHERE department_id = ? AND patient_id = ? "
                            + "ORDER BY version",
                    (rs, index) -> new Event(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                            rs.getLong(3), rs.getLong(4), rs.getString(5), rs.getBoolean(6), rs.getBoolean(7),
                            rs.getString(8), rs.getString(9), rs.getLong(10), rs.getString(11),
                            rs.getTimestamp(12).toInstant()),
                    departmentId, patientId));
        });
    }

    /** State as of a frozen instant, reconstructed from immutable events and never rewritten. */
    public List<State> asOf(HandoverService.Actor actor, UUID departmentId, Collection<Long> patientIds,
            Instant asOf) {
        requireTarget(actor, departmentId);
        if (asOf == null) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Потрібен момент зрізу ППР.");
        }
        List<Long> ids = validatedIds(patientIds);
        return tx.execute(status -> {
            requireAccess(actor, departmentId);
            if (ids.isEmpty()) {
                return List.of();
            }
            String placeholders = String.join(", ", Collections.nCopies(ids.size(), "?"));
            List<Object> params = new ArrayList<>();
            params.add(departmentId);
            params.add(Timestamp.from(asOf));
            params.addAll(ids);
            Map<Long, State> latest = new LinkedHashMap<>();
            jdbc.query("SELECT department_id, patient_id, version, new_active, new_comment, actor_id, actor_role, "
                            + "occurred_at FROM patient_ppr_events WHERE department_id = ? AND occurred_at <= ? "
                            + "AND patient_id IN (" + placeholders + ") ORDER BY patient_id, version",
                    (RowCallbackHandler) rs -> {
                        long patientId = rs.getLong("patient_id");
                        boolean active = rs.getBoolean("new_active");
                        latest.put(patientId, new State(departmentId, patientId, active,
                                active ? rs.getString("new_comment") : null, rs.getLong("version"),
                                rs.getLong("actor_id"), rs.getString("actor_role"),
                                rs.getTimestamp("occurred_at").toInstant()));
                    }, params.toArray());
            return List.copyOf(latest.values());
        });
    }

    /**
     * SET / EDIT / CLEAR with exact replay, version check and one atomic audit event.
     * Patient-to-department verification happens before the transaction, so no external
     * read is performed while a database lock is held.
     */
    public State change(HandoverService.Actor actor, UUID departmentId, long patientId, Change input) {
        requireTarget(actor, departmentId);
        if (patientId <= 0) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректний ідентифікатор пацієнта.");
        }
        if (input == null || input.requestKey() == null || input.expectedVersion() < 0) {
            throw new HandoverFailure(400, "VALIDATION_ERROR",
                    "Потрібні ключ запиту та очікувана версія.");
        }
        String action = action(input.action());
        String comment = comment(action, input.comment());
        requirePatientInDepartment(patientId, departmentId);
        String fingerprint = hash(departmentId, patientId, action, comment, input.expectedVersion());
        return tx.execute(status -> {
            requireAccess(actor, departmentId);
            if (replay(actor, input.requestKey(), fingerprint)) {
                return stateOf(departmentId, patientId).orElseThrow(() ->
                        new HandoverFailure(404, "NOT_FOUND", "Стан ППР не знайдено."));
            }
            String blocked = blockedReason(actor, departmentId, clock.instant());
            if (blocked != null) {
                throw new HandoverFailure(403, "FORBIDDEN",
                        "Керувати ППР може чинний приймач зміни або завідувач цього відділення.");
            }
            State current = lockState(departmentId, patientId);
            long currentVersion = current == null ? 0 : current.version();
            if (input.expectedVersion() != currentVersion) {
                throw new HandoverFailure(409, "VERSION_CONFLICT",
                        "Ознаку ППР змінено. Оновіть версію.");
            }
            Instant now = clock.instant();
            if ("SET".equals(action)) {
                if (current != null && current.active()) {
                    throw new HandoverFailure(422, "BUSINESS_RULE",
                            "Пацієнт уже має активну ознаку ППР. Використайте редагування коментаря.");
                }
                long version = currentVersion + 1;
                upsert(departmentId, patientId, true, comment, version, actor, now, current == null);
                UUID eventId = appendEvent(departmentId, patientId, version, "SET", false, true, null, comment,
                        actor, now, input.requestKey(), fingerprint);
                emit(eventId, actor, departmentId, patientId);
                return new State(departmentId, patientId, true, comment, version, actor.id(), actor.role(), now);
            }
            if (current == null || !current.active()) {
                throw new HandoverFailure(422, "BUSINESS_RULE",
                        "Немає активної ознаки ППР для цієї дії.");
            }
            if ("EDIT".equals(action)) {
                if (current.comment() != null && current.comment().equals(comment)) {
                    return current;
                }
                long version = currentVersion + 1;
                upsert(departmentId, patientId, true, comment, version, actor, now, false);
                UUID eventId = appendEvent(departmentId, patientId, version, "EDIT", true, true, current.comment(), comment,
                        actor, now, input.requestKey(), fingerprint);
                emit(eventId, actor, departmentId, patientId);
                return new State(departmentId, patientId, true, comment, version, actor.id(), actor.role(), now);
            }
            long version = currentVersion + 1;
            upsert(departmentId, patientId, false, null, version, actor, now, false);
            UUID eventId = appendEvent(departmentId, patientId, version, "CLEAR", true, false, current.comment(), null,
                    actor, now, input.requestKey(), fingerprint);
            emit(eventId, actor, departmentId, patientId);
            return new State(departmentId, patientId, false, null, version, actor.id(), actor.role(), now);
        });
    }

    /** True when this actor may change PPR for the department right now. */
    public boolean canChange(HandoverService.Actor actor, UUID departmentId) {
        return actor != null && departmentId != null
                && blockedReason(actor, departmentId, clock.instant()) == null;
    }

    private String blockedReason(HandoverService.Actor actor, UUID departmentId, Instant now) {
        if ("HEAD_OF_DEPARTMENT".equals(actor.role())) {
            return null;
        }
        if (!"DOCTOR".equals(actor.role())) {
            return ROLE_BLOCKED;
        }
        if (!core.member(actor.id(), departmentId, false) && !core.assigned(actor.id(), departmentId)) {
            return NOT_MEMBER;
        }
        if (duty == null || !duty.personallyAccepted(actor, departmentId, now)) {
            return NOT_ON_DUTY;
        }
        return null;
    }

    /** MIS read before the transaction; a changed or foreign stay is rejected, not guessed. */
    private void requirePatientInDepartment(long patientId, UUID departmentId) {
        if (mis == null) {
            throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE",
                    "Джерело пацієнтів недоступне.");
        }
        Long mapped;
        try {
            mapped = jdbc.query("SELECT mis_department_id FROM handover_departments "
                            + "WHERE department_id = ? AND mis_department_id IS NOT NULL",
                    (rs, index) -> rs.getObject(1, Long.class), departmentId).stream().findFirst().orElse(null);
        } catch (RuntimeException unavailable) {
            throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE",
                    "Відділення тимчасово недоступне.");
        }
        if (mapped == null) {
            throw new HandoverFailure(404, "NOT_FOUND", "Відділення недоступне.");
        }
        PatientDTO patient;
        try {
            patient = mis.getPatient(patientId).orElseThrow(() ->
                    new HandoverFailure(404, "NOT_FOUND", "Пацієнта не знайдено."));
        } catch (HandoverFailure failure) {
            throw failure;
        } catch (RuntimeException unavailable) {
            throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE",
                    "Джерело пацієнтів тимчасово недоступне.");
        }
        if (patient.getDepartmentId() == null || !mapped.equals(patient.getDepartmentId())) {
            throw new HandoverFailure(422, "BUSINESS_RULE",
                    "Пацієнт не належить цьому відділенню.");
        }
    }

    private List<State> loadStates(UUID departmentId, List<Long> ids) {
        String placeholders = String.join(", ", Collections.nCopies(ids.size(), "?"));
        List<Object> params = new ArrayList<>();
        params.add(departmentId);
        params.addAll(ids);
        return List.copyOf(jdbc.query("SELECT department_id, patient_id, active, comment, version, "
                        + "last_actor_id, last_actor_role, last_changed_at FROM patient_ppr_state "
                        + "WHERE department_id = ? AND patient_id IN (" + placeholders + ") "
                        + "ORDER BY patient_id",
                (rs, index) -> new State(rs.getObject(1, UUID.class), rs.getLong(2), rs.getBoolean(3),
                        rs.getString(4), rs.getLong(5), rs.getLong(6), rs.getString(7),
                        rs.getTimestamp(8).toInstant()),
                params.toArray()));
    }

    private Optional<State> stateOf(UUID departmentId, long patientId) {
        return jdbc.query("SELECT department_id, patient_id, active, comment, version, last_actor_id, "
                        + "last_actor_role, last_changed_at FROM patient_ppr_state "
                        + "WHERE department_id = ? AND patient_id = ?",
                (rs, index) -> new State(rs.getObject(1, UUID.class), rs.getLong(2), rs.getBoolean(3),
                        rs.getString(4), rs.getLong(5), rs.getLong(6), rs.getString(7),
                        rs.getTimestamp(8).toInstant()), departmentId, patientId).stream().findFirst();
    }

    private State lockState(UUID departmentId, long patientId) {
        return stateOfLocked(departmentId, patientId);
    }

    private State stateOfLocked(UUID departmentId, long patientId) {
        var rows = jdbc.query("SELECT department_id, patient_id, active, comment, version, last_actor_id, "
                        + "last_actor_role, last_changed_at FROM patient_ppr_state "
                        + "WHERE department_id = ? AND patient_id = ? FOR UPDATE",
                (rs, index) -> new State(rs.getObject(1, UUID.class), rs.getLong(2), rs.getBoolean(3),
                        rs.getString(4), rs.getLong(5), rs.getLong(6), rs.getString(7),
                        rs.getTimestamp(8).toInstant()), departmentId, patientId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private void upsert(UUID departmentId, long patientId, boolean active, String comment, long version,
            HandoverService.Actor actor, Instant now, boolean insert) {
        if (insert) {
            try {
                jdbc.update("INSERT INTO patient_ppr_state (department_id, patient_id, active, comment, version, "
                                + "last_actor_id, last_actor_role, last_changed_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                        departmentId, patientId, active, comment, version, actor.id(), actor.role(),
                        Timestamp.from(now));
            } catch (DuplicateKeyException concurrent) {
                throw new HandoverFailure(409, "VERSION_CONFLICT",
                        "Ознаку ППР змінено паралельно. Оновіть дані.");
            }
        } else {
            jdbc.update("UPDATE patient_ppr_state SET active = ?, comment = ?, version = ?, "
                            + "last_actor_id = ?, last_actor_role = ?, last_changed_at = ? "
                            + "WHERE department_id = ? AND patient_id = ?",
                    active, comment, version, actor.id(), actor.role(), Timestamp.from(now),
                    departmentId, patientId);
        }
    }

    private UUID appendEvent(UUID departmentId, long patientId, long version, String type,
            boolean oldActive, boolean newActive, String oldComment, String newComment,
            HandoverService.Actor actor, Instant now, UUID requestKey, String fingerprint) {
        UUID eventId = UUID.randomUUID();
        try {
            jdbc.update("INSERT INTO patient_ppr_events (id, department_id, patient_id, version, event_type, "
                            + "old_active, new_active, old_comment, new_comment, actor_id, actor_role, occurred_at, "
                            + "request_key, payload_hash) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    eventId, departmentId, patientId, version, type, oldActive, newActive,
                    oldComment, newComment, actor.id(), actor.role(), Timestamp.from(now),
                    requestKey, fingerprint);
        } catch (DuplicateKeyException duplicate) {
            throw new HandoverFailure(409, "IDEMPOTENCY_CONFLICT",
                    "Ключ запиту вже використано з іншим вмістом.");
        } catch (DataIntegrityViolationException invalid) {
            throw new HandoverFailure(409, "VERSION_CONFLICT",
                    "Історію ППР змінено паралельно. Оновіть дані.");
        }
        return eventId;
    }

    private void emit(UUID eventId, HandoverService.Actor actor, UUID departmentId, long patientId) {
        audit.append("handover.patient_ppr.change", actor,
                new AuditEvent.AuditTarget("PatientPpr", departmentId.toString(), Long.toString(patientId)),
                List.of(new AuditEvent.AuditTarget("PatientPprEvent", eventId.toString(), null)));
    }

    /** Exact request replay returns the current state without a second event. */
    private boolean replay(HandoverService.Actor actor, UUID requestKey, String fingerprint) {
        var rows = jdbc.query("SELECT payload_hash FROM patient_ppr_events "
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

    private static String action(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!List.of("SET", "EDIT", "CLEAR").contains(normalized)) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Невідома дія ППР.");
        }
        return normalized;
    }

    private static String comment(String action, String value) {
        if ("CLEAR".equals(action)) {
            return null;
        }
        if (value == null || value.trim().isEmpty() || value.trim().length() > 500) {
            throw new HandoverFailure(400, "VALIDATION_ERROR",
                    "Потрібен непорожній коментар до 500 символів.");
        }
        return value.trim();
    }

    private void requireAccess(HandoverService.Actor actor, UUID departmentId) {
        if ("ADMINISTRATOR".equals(actor.role()) || "HEAD_OF_DEPARTMENT".equals(actor.role())) {
            return;
        }
        if ("DOCTOR".equals(actor.role())
                && (core.member(actor.id(), departmentId, false) || core.assigned(actor.id(), departmentId))) {
            return;
        }
        throw new HandoverFailure(404, "NOT_FOUND", "Відділення недоступне.");
    }

    private static void requireTarget(HandoverService.Actor actor, UUID departmentId) {
        if (actor == null || departmentId == null) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Потрібні користувач і відділення.");
        }
    }

    private static List<Long> validatedIds(Collection<Long> patientIds) {
        if (patientIds == null) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Потрібен список пацієнтів.");
        }
        if (patientIds.size() > MAX_BATCH) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Забагато пацієнтів в одному запиті.");
        }
        List<Long> ids = new ArrayList<>(patientIds.size());
        for (Long id : patientIds) {
            if (id == null || id <= 0) {
                throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректний ідентифікатор пацієнта.");
            }
            ids.add(id);
        }
        return List.copyOf(ids);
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
}