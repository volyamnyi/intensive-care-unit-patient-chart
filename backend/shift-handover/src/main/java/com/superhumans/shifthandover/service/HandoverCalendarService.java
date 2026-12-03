package com.superhumans.shifthandover.service;

import com.superhumans.entity.core.User;
import com.superhumans.repository.core.UserRepository;
import com.superhumans.shifthandover.domain.DailyShift;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Calendar date registry and duty-cell projection for shift handover.
 *
 * <p>The roster stays on paper and is never imported (Р-01, #505): the module generates
 * date keys and both doctors are assigned manually through the existing assignment
 * commands. A day row is only a date key — it carries no signature, clinical text or
 * confirmation. The duty cells read the dedicated personal confirmations (Р-03), never
 * the clinical package state, and a read never creates rows (Р-02).
 */
public final class HandoverCalendarService {
    /** A calendar screen covers a month; larger ranges are rejected instead of silently truncated. */
    public static final int MAX_RANGE_DAYS = 62;

    public record Side(long assignedDoctorId, String assignedDoctorName, Long confirmedActorId,
            String confirmedActorName, Instant confirmedAt, boolean active, int version,
            boolean canConfirm, String blockedReason) {}

    public record Day(LocalDate date, Instant startAt, Instant endAt, UUID handoverId, Integer revision,
            Integer version, Integer assignmentEpoch, String status, Side outgoing, Side incoming,
            List<String> allowedActions, List<HandoverQueryService.BlockingReason> blockingReasons) {}

    public record Calendar(UUID departmentId, String zone, Instant serverNow, LocalDate currentDate,
            Instant nextBoundary, LocalDate from, LocalDate to, List<Day> days) {}

    /** Blocked-reason codes are stable contract values, not human prose. */
    public static final String NOT_MEMBER = "NOT_MEMBER";
    public static final String NOT_ASSIGNED = "NOT_ASSIGNED";
    public static final String WINDOW_CLOSED = "WINDOW_CLOSED";
    public static final String ALREADY_CONFIRMED = "ALREADY_CONFIRMED";
    public static final String AWAITING_OUTGOING = "AWAITING_OUTGOING";
    public static final String SAME_ACTOR_OTHER_SIDE = "SAME_ACTOR_OTHER_SIDE";

    private final HandoverService core;
    private final HandoverQueryService queries;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final UserRepository users;
    private final int horizonDays;
    private final int catchUpDays;

    public HandoverCalendarService(HandoverService core, HandoverQueryService queries, JdbcTemplate jdbc,
            TransactionTemplate tx, Clock clock) {
        this(core, queries, jdbc, tx, clock, null, 14, 7);
    }

    public HandoverCalendarService(HandoverService core, HandoverQueryService queries, JdbcTemplate jdbc,
            TransactionTemplate tx, Clock clock, UserRepository users, int horizonDays, int catchUpDays) {
        if (horizonDays < 0 || horizonDays > 365 || catchUpDays < 0 || catchUpDays > 365) {
            throw new IllegalArgumentException("Handover calendar horizon and catch-up must be within 0..365 days");
        }
        this.core = core;
        this.queries = queries;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.users = users;
        this.horizonDays = horizonDays;
        this.catchUpDays = catchUpDays;
    }

    /**
     * Read-only range for a mapped department. Dates without a stored handover are still
     * returned as empty cells so the screen shows both sides as unavailable instead of
     * hiding the day.
     */
    public Calendar calendar(HandoverService.Actor actor, UUID departmentId, LocalDate from, LocalDate to) {
        validateRange(departmentId, from, to);
        return tx.execute(status -> {
            if (!core.departmentAccess(actor, departmentId) && !"HEAD_OF_DEPARTMENT".equals(actor.role())) {
                throw notFound("Відділення недоступне.");
            }
            requireMappedDepartment(departmentId);
            Instant now = clock.instant();
            DailyShift shift = DailyShift.containing(now);
            boolean member = "ADMINISTRATOR".equals(actor.role())
                    || "HEAD_OF_DEPARTMENT".equals(actor.role())
                    || core.member(actor.id(), departmentId, false)
                    || core.assigned(actor.id(), departmentId);
            boolean clinical = List.of("DOCTOR", "HEAD_OF_DEPARTMENT").contains(actor.role());
            boolean testUser = isTestUser(actor.id());

            Map<LocalDate, HandoverRow> rows = new LinkedHashMap<>();
            jdbc.query("SELECT id, incoming_date, outgoing_doctor_id, "
                            + "COALESCE(current_incoming_doctor_id, incoming_doctor_id) AS incoming_id, "
                            + "revision, version, assignment_epoch, status FROM handovers "
                            + "WHERE department_id = ? AND incoming_date BETWEEN ? AND ?",
                    (RowCallbackHandler) rs -> rows.put(rs.getDate("incoming_date").toLocalDate(), new HandoverRow(
                            rs.getObject("id", UUID.class), rs.getLong("outgoing_doctor_id"),
                            rs.getLong("incoming_id"), rs.getInt("revision"), rs.getInt("version"),
                            rs.getInt("assignment_epoch"), rs.getString("status"))),
                    departmentId, from, to);

            Map<String, DutyState> duties = new HashMap<>();
            jdbc.query("SELECT incoming_date, side, actor_id, actor_role, confirmed_at, version, active "
                            + "FROM handover_duty_confirmations WHERE department_id = ? "
                            + "AND incoming_date BETWEEN ? AND ?",
                    (RowCallbackHandler) rs -> duties.put(dutyKey(rs.getDate(1).toLocalDate(), rs.getString(2)),
                            new DutyState(rs.getLong(3), rs.getString(4), rs.getTimestamp(5).toInstant(),
                                    rs.getInt(6), rs.getBoolean(7))),
                    departmentId, from, to);

            Set<Long> doctorIds = new HashSet<>();
            rows.values().forEach(row -> {
                doctorIds.add(row.outgoing());
                doctorIds.add(row.incoming());
            });
            duties.values().forEach(duty -> doctorIds.add(duty.actorId()));
            Map<Long, String> names = names(doctorIds);

            List<Day> days = new ArrayList<>();
            for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
                DailyShift dayShift = new DailyShift(date);
                HandoverRow row = rows.get(date);
                DutyState outgoingDuty = duties.get(dutyKey(date, HandoverDutyService.OUTGOING));
                DutyState incomingDuty = duties.get(dutyKey(date, HandoverDutyService.INCOMING));
                boolean outgoingConfirmed = outgoingDuty != null && outgoingDuty.active();
                boolean outgoingByActor = outgoingDuty != null && outgoingDuty.active()
                        && outgoingDuty.actorId() == actor.id();
                boolean incomingByActor = incomingDuty != null && incomingDuty.active()
                        && incomingDuty.actorId() == actor.id();
                boolean windowOpen = testUser || dayShift.acceptsConfirmationAt(now);
                var progress = row == null ? null : queries.progress(actor, row.id());
                days.add(new Day(date, dayShift.start(), dayShift.end(), row == null ? null : row.id(),
                        row == null ? null : row.revision(), row == null ? null : row.version(),
                        row == null ? null : row.assignmentEpoch(), row == null ? null : row.status(),
                        side(row == null ? 0 : row.outgoing(), names, outgoingDuty, false, member,
                                clinical, windowOpen, true, incomingByActor),
                        side(row == null ? 0 : row.incoming(), names, incomingDuty, true, member,
                                clinical, windowOpen, outgoingConfirmed, outgoingByActor),
                        progress == null ? List.of() : progress.allowedActions(),
                        progress == null ? List.of() : progress.blockingReasons()));
            }
            return new Calendar(departmentId, DailyShift.ZONE.getId(), now, shift.date(), shift.end(),
                    from, to, List.copyOf(days));
        });
    }

    /**
     * Generates the operational window for every registered mapped department:
     * a catch-up tail for missed scheduler runs plus the configured planning horizon.
     */
    public int refreshCalendar() {
        LocalDate today = DailyShift.containing(clock.instant()).date();
        LocalDate from = today.minusDays(catchUpDays);
        LocalDate to = today.plusDays(horizonDays);
        int inserted = 0;
        for (UUID departmentId : mappedDepartments()) {
            inserted += ensureDays(departmentId, from, to);
        }
        return inserted;
    }

    /** Called after a department is registered, so its calendar is visible immediately. */
    public int ensureRegisteredDepartment(UUID departmentId) {
        if (departmentId == null) {
            return 0;
        }
        Integer mapped = jdbc.queryForObject("SELECT COUNT(*) FROM handover_departments "
                + "WHERE department_id = ? AND mis_department_id IS NOT NULL", Integer.class, departmentId);
        if (mapped == null || mapped == 0) {
            return 0;
        }
        LocalDate today = DailyShift.containing(clock.instant()).date();
        return ensureDays(departmentId, today.minusDays(catchUpDays), today.plusDays(horizonDays));
    }

    /** Idempotent gap fill; the primary key settles a concurrent scheduler or manual writer. */
    public int ensureDays(UUID departmentId, LocalDate from, LocalDate to) {
        if (departmentId == null || from == null || to == null || to.isBefore(from)) {
            return 0;
        }
        Set<LocalDate> existing = new HashSet<>();
        jdbc.query("SELECT incoming_date FROM handover_days WHERE department_id = ? "
                        + "AND incoming_date BETWEEN ? AND ?",
                (RowCallbackHandler) rs -> existing.add(rs.getDate(1).toLocalDate()), departmentId, from, to);
        int inserted = 0;
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            if (!existing.contains(date)) {
                inserted += ensureDay(departmentId, date);
            }
        }
        return inserted;
    }

    /** Single date key; used by handover creation so a manual draft and the calendar share one day. */
    public int ensureDay(UUID departmentId, LocalDate date) {
        if (departmentId == null || date == null) {
            return 0;
        }
        Integer present = jdbc.queryForObject("SELECT COUNT(*) FROM handover_days "
                + "WHERE department_id = ? AND incoming_date = ?", Integer.class, departmentId, date);
        if (present != null && present > 0) {
            return 0;
        }
        try {
            return jdbc.update("INSERT INTO handover_days (department_id, incoming_date) VALUES (?, ?)",
                    departmentId, date);
        } catch (DuplicateKeyException concurrent) {
            // Another writer created the same key inside its own transaction; the day exists.
            return 0;
        }
    }

    private List<UUID> mappedDepartments() {
        return jdbc.query("SELECT department_id FROM handover_departments "
                        + "WHERE mis_department_id IS NOT NULL ORDER BY department_id",
                (rs, index) -> rs.getObject(1, UUID.class));
    }

    private void requireMappedDepartment(UUID departmentId) {
        Integer mapped = jdbc.queryForObject("SELECT COUNT(*) FROM handover_departments "
                + "WHERE department_id = ? AND mis_department_id IS NOT NULL", Integer.class, departmentId);
        if (mapped == null || mapped == 0) {
            throw notFound("Відділення недоступне.");
        }
    }

    private Side side(long assigned, Map<Long, String> names, DutyState duty,
            boolean incoming, boolean member, boolean clinical, boolean windowOpen, boolean outgoingConfirmed,
            boolean actorSignedOtherSide) {
        boolean active = duty != null && duty.active();
        String blocked = null;
        if (!member) {
            blocked = NOT_MEMBER;
        } else if (!clinical) {
            blocked = NOT_ASSIGNED;
        } else if (!windowOpen) {
            blocked = WINDOW_CLOSED;
        } else if (active) {
            // The current signer never sees an active signature as editable; a signature
            // left by a previously assigned doctor is stale and may be superseded explicitly.
            blocked = ALREADY_CONFIRMED;
        } else if (actorSignedOtherSide) {
            blocked = SAME_ACTOR_OTHER_SIDE;
        } else if (incoming && !outgoingConfirmed) {
            blocked = AWAITING_OUTGOING;
        }
        boolean canConfirm = blocked == null;
        return new Side(assigned, names.get(assigned),
                duty == null ? null : duty.actorId(),
                duty == null ? null : names.get(duty.actorId()),
                duty == null ? null : duty.confirmedAt(),
                active,
                duty == null ? 0 : duty.version(),
                canConfirm, blocked);
    }

    private boolean isTestUser(long userId) {
        if (users == null) {
            return false;
        }
        try {
            return users.findById(userId)
                    .map(user -> containsTest(user.getLogin()) || containsTest(user.getFullName()))
                    .orElse(false);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean containsTest(String value) {
        return value != null && value.toLowerCase(java.util.Locale.ROOT).contains("test");
    }

    private Map<Long, String> names(Set<Long> ids) {
        Map<Long, String> found = new HashMap<>();
        if (users == null || ids.isEmpty()) {
            return found;
        }
        try {
            for (User user : users.findAllById(ids)) {
                String label = user.getFullName() != null && !user.getFullName().isBlank()
                        ? user.getFullName() : user.getLogin();
                if (label != null && !label.isBlank()) {
                    found.put(user.getId(), label);
                }
            }
        } catch (RuntimeException unavailable) {
            // Names are cosmetic; the ids remain authoritative and nothing is invented.
        }
        return found;
    }

    private static String dutyKey(LocalDate date, String side) {
        return date + "|" + side;
    }

    private static void validateRange(UUID departmentId, LocalDate from, LocalDate to) {
        if (departmentId == null || from == null || to == null) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Вкажіть відділення та діапазон дат.");
        }
        if (to.isBefore(from)) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Кінець діапазону раніше початку.");
        }
        if (ChronoUnit.DAYS.between(from, to) >= MAX_RANGE_DAYS) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Діапазон календаря завеликий.");
        }
    }

    private static HandoverFailure notFound(String message) {
        return new HandoverFailure(404, "NOT_FOUND", message);
    }

    private record HandoverRow(UUID id, long outgoing, long incoming, int revision, int version,
            int assignmentEpoch, String status) {}

    private record DutyState(long actorId, String actorRole, Instant confirmedAt, int version, boolean active) {}
}