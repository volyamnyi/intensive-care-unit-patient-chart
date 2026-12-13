package com.superhumans.equipment;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditEvent;
import com.superhumans.exception.BadRequestException;
import com.superhumans.exception.VersionConflictException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Weekly equipment-check schedule in Europe/Kyiv. All calculations use the
 * injected clock: the next check, the next reminder and the check date that
 * reminder covers. A check-day change records the Kyiv local effective date;
 * reminder/time changes never rewrite that history. The update and its audit
 * fact commit together through {@link EquipmentCommandExecutor}.
 */
@Service
public class EquipmentScheduleService {

    public static final ZoneId KYIV = ZoneId.of("Europe/Kyiv");
    private static final Pattern TIME = Pattern.compile("(?:[01][0-9]|2[0-3]):[0-5][0-9]");

    public record Settings(Integer checkDay, Integer reminderDay, String reminderTime,
                           Integer revision) {
    }

    public record ScheduleView(String reminderTime, int revision, int checkDay, int reminderDay,
                               String nextCheck, String reminderFor, String nextReminder) {
    }

    private record Stored(LocalTime reminderTime, int revision, int checkDay, int reminderDay,
                          LocalDate effective) {
    }

    private final JdbcTemplate coreJdbc;
    private final EquipmentCommandExecutor executor;
    private final Clock clock;

    public EquipmentScheduleService(@Qualifier("coreJdbcTemplate") JdbcTemplate coreJdbc,
                                    EquipmentCommandExecutor executor, Clock clock) {
        this.coreJdbc = coreJdbc;
        this.executor = executor;
        this.clock = clock;
    }

    public ScheduleView read() {
        return load(null, null, null);
    }

    public ScheduleView preview(int checkDay, int reminderDay, String time) {
        validateDay(checkDay, true);
        validateDay(reminderDay, true);
        LocalTime parsed = parseTime(time);
        Stored stored = stored();
        return preview(parsed, stored.revision(), checkDay, reminderDay, stored.effective(), now());
    }

    public ScheduleView update(Settings form, Long actorId) {
        validateUpdate(form, actorId);
        LocalTime time = parseTime(form.reminderTime());
        LocalDate today = now().toLocalDate();
        return executor.execute(
                () -> applyUpdate(form, time, today),
                result -> event(result, actorId));
    }

    private ScheduleView load(Integer checkDay, Integer reminderDay, LocalTime time) {
        Stored stored = stored();
        return preview(time == null ? stored.reminderTime() : time, stored.revision(),
                checkDay == null ? stored.checkDay() : checkDay,
                reminderDay == null ? stored.reminderDay() : reminderDay,
                stored.effective(), now());
    }

    private Stored stored() {
        List<Stored> rows = coreJdbc.query("""
                SELECT s.reminder_time, s.revision, s.check_day, s.reminder_day,
                    (SELECT max(effective_date) FROM equipment_check_day_history) AS effective
                FROM equipment_check_schedule s
                WHERE singleton
                """, (row, number) -> new Stored(
                row.getTime("reminder_time").toLocalTime(),
                row.getInt("revision"),
                row.getInt("check_day"),
                row.getInt("reminder_day"),
                row.getObject("effective", LocalDate.class)));
        if (rows.isEmpty()) {
            throw new IllegalStateException("Графік перевірок не налаштований");
        }
        return rows.get(0);
    }

    private ScheduleView applyUpdate(Settings form, LocalTime time, LocalDate today) {
        List<Stored> rows = coreJdbc.query("""
                WITH prior AS (
                    SELECT check_day FROM equipment_check_schedule
                    WHERE singleton AND revision = ? FOR UPDATE
                ), updated AS (
                    UPDATE equipment_check_schedule s
                    SET reminder_time = ?::time,
                        check_day = COALESCE(?::integer, s.check_day),
                        reminder_day = COALESCE(?::integer, s.reminder_day),
                        revision = s.revision + 1
                    FROM prior
                    WHERE singleton
                    RETURNING s.revision, s.check_day, s.reminder_day, prior.check_day AS old_day
                ), logged AS (
                    INSERT INTO equipment_check_day_history(effective_date, check_day)
                    SELECT ?::date, check_day FROM updated WHERE check_day <> old_day
                    ON CONFLICT(effective_date) DO UPDATE SET check_day = EXCLUDED.check_day
                    RETURNING effective_date
                )
                SELECT updated.revision, updated.check_day, updated.reminder_day,
                    COALESCE((SELECT effective_date FROM logged),
                        (SELECT max(effective_date) FROM equipment_check_day_history)) AS effective
                FROM updated
                """, (row, number) -> new Stored(
                time,
                row.getInt("revision"),
                row.getInt("check_day"),
                row.getInt("reminder_day"),
                row.getObject("effective", LocalDate.class)),
                form.revision(), form.reminderTime(), form.checkDay(), form.reminderDay(), today);
        if (rows.isEmpty()) {
            throw new VersionConflictException("Графік уже змінено");
        }
        Stored stored = rows.get(0);
        return preview(stored.reminderTime(), stored.revision(), stored.checkDay(),
                stored.reminderDay(), stored.effective(), now());
    }

    /**
     * Pure calculation, shared by read/preview/update and the fixed-clock unit
     * tests. `effective` is the latest check-day change date (or null); if the
     * computed covered check precedes it, both covered and reminder advance a
     * week until the reminder belongs to a check on/after the change.
     */
    public static ScheduleView preview(LocalTime time, int revision, int checkDay, int reminderDay,
                                       LocalDate effective, ZonedDateTime now) {
        LocalDate today = now.toLocalDate();
        LocalDate nextCheck = today.with(
                TemporalAdjusters.nextOrSame(DayOfWeek.of(checkDay)));
        LocalDate reminderDayDate = today.with(
                TemporalAdjusters.nextOrSame(DayOfWeek.of(reminderDay)));
        ZonedDateTime reminder = reminderDayDate.atTime(time).atZone(KYIV);
        if (!reminder.isAfter(now)) {
            reminder = reminder.plusWeeks(1);
        }
        LocalDate covered = reminder.toLocalDate().with(
                TemporalAdjusters.previousOrSame(DayOfWeek.of(checkDay)));
        while (effective != null && covered.isBefore(effective)) {
            covered = covered.plusWeeks(1);
            reminder = reminder.plusWeeks(1);
        }
        return new ScheduleView(time.toString(), revision, checkDay, reminderDay,
                nextCheck.toString(), covered.toString(),
                reminder.toOffsetDateTime().toString());
    }

    private void validateUpdate(Settings form, Long actorId) {
        if (form == null || actorId == null || actorId <= 0
                || form.revision() == null || form.revision() < 0
                || form.reminderTime() == null) {
            throw new BadRequestException("Некоректні дані графіка");
        }
        validateDay(form.checkDay(), false);
        validateDay(form.reminderDay(), false);
        parseTime(form.reminderTime());
    }

    private static void validateDay(Integer day, boolean required) {
        if (day == null) {
            if (required) {
                throw new BadRequestException("Потрібен день тижня 1–7");
            }
            return;
        }
        if (day < 1 || day > 7) {
            throw new BadRequestException("День тижня має бути 1–7");
        }
    }

    private static LocalTime parseTime(String value) {
        if (value == null || !TIME.matcher(value).matches()) {
            throw new BadRequestException("Час має бути у форматі HH:mm");
        }
        try {
            return LocalTime.parse(value);
        } catch (DateTimeParseException failure) {
            throw new BadRequestException("Час має бути у форматі HH:mm");
        }
    }

    private ZonedDateTime now() {
        return ZonedDateTime.ofInstant(clock.instant(), KYIV);
    }

    private AuditEvent event(ScheduleView result, long actorId) {
        return AuditEvent.builder()
                .actor(new AuditEvent.AuditActor(
                        AuditEvent.ActorType.USER, Long.toString(actorId), null, null,
                        Set.of(), null, null))
                .eventClass(EventClass.BUSINESS)
                .module("platform")
                .functionalArea("equipment")
                .action(EquipmentAuditActions.SCHEDULE_CHANGE)
                .actionType(ActionType.UPDATE)
                .target(new AuditEvent.AuditTarget("EquipmentSchedule", "singleton", null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .affectedRecords(1)
                .source(AuditEvent.AuditSource.API)
                .build();
    }
}