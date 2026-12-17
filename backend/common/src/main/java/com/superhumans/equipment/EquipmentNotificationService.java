package com.superhumans.equipment;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Read-only notification preview (#536). It calculates what would be sent on a
 * selected Kyiv day from the saved schedule, recipients and current
 * checklists; it never sends mail or mutates data. EQ-17/#537 reuses the same
 * preview before a manual test send.
 */
@Service
public class EquipmentNotificationService {

    public static final ZoneId KYIV = ZoneId.of("Europe/Kyiv");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    public record Letter(String subject, String body) {
    }

    public record Preview(LocalDate day, String reminderAt, LocalDate checkFor,
                          String faultRecipients, String missedRecipients, List<Letter> faults,
                          Letter missed, boolean applicable) {
    }

    private record Settings(int checkDay, int reminderDay, LocalTime time, String faults,
                            String missed, LocalDate effective) {
    }

    private final JdbcTemplate coreJdbc;
    private final Clock clock;

    public EquipmentNotificationService(@Qualifier("coreJdbcTemplate") JdbcTemplate coreJdbc,
                                        Clock clock) {
        this.coreJdbc = coreJdbc;
        this.clock = clock;
    }

    public Preview preview(LocalDate selectedDay) {
        LocalDate selected = selectedDay == null
                ? LocalDate.ofInstant(clock.instant(), KYIV) : selectedDay;
        Settings settings = coreJdbc.queryForObject("""
                SELECT s.check_day, s.reminder_day, s.reminder_time,
                    s.fault_recipients, s.missed_recipients,
                    (SELECT max(effective_date) FROM equipment_check_day_history) AS effective
                FROM equipment_check_schedule s WHERE singleton
                """, (row, number) -> new Settings(
                row.getInt("check_day"),
                row.getInt("reminder_day"),
                row.getTime("reminder_time").toLocalTime(),
                row.getString("fault_recipients"),
                row.getString("missed_recipients"),
                row.getObject("effective", LocalDate.class)));

        LocalDate reminderDay = selected.with(
                TemporalAdjusters.previousOrSame(DayOfWeek.of(settings.reminderDay())));
        ZonedDateTime reminder = reminderDay.atTime(settings.time()).atZone(KYIV);
        LocalDate checkFor = reminderDay.with(
                TemporalAdjusters.previousOrSame(DayOfWeek.of(settings.checkDay())));
        boolean applicable = settings.effective() == null
                || !checkFor.isBefore(settings.effective());

        List<String> rooms = applicable ? coreJdbc.query("""
                SELECT r.name FROM equipment_room r
                WHERE NOT EXISTS (
                    SELECT 1 FROM equipment_check c
                    WHERE c.room_id = r.id AND c.kind = 'weekly'
                      AND c.created_at >= ?
                      AND c.created_at <= ?
                )
                ORDER BY r.id
                """, (row, number) -> row.getString(1),
                checkFor.atStartOfDay(KYIV).toOffsetDateTime(),
                reminder.toOffsetDateTime()) : List.of();
        Letter missed = rooms.isEmpty() ? null : new Letter(
                "Пропущена планова перевірка за " + DATE.format(checkFor),
                "Кабінети без планового чек-листа на час нагадування:\n"
                        + String.join("\n", rooms));

        List<Letter> faults = coreJdbc.query("""
                WITH observations AS (
                    SELECT c.*, x,
                        lag((x->>'ok')::boolean) OVER (
                            PARTITION BY x->>'id' ORDER BY c.created_at, c.id) AS previous_ok
                    FROM equipment_check c
                    CROSS JOIN LATERAL jsonb_array_elements(
                        COALESCE(c.corrected_items, c.items)) x
                    WHERE c.created_at < ?
                )
                SELECT room_name, full_name, x->>'name' AS equipment, x->>'note' AS note,
                    to_char(created_at AT TIME ZONE 'Europe/Kyiv',
                        'DD.MM.YYYY HH24:MI') AS checked
                FROM observations
                WHERE created_at >= ?
                  AND previous_ok IS DISTINCT FROM false
                  AND (x->>'ok')::boolean = false
                ORDER BY created_at, id, x->>'name'
                """, (row, number) -> {
                String note = row.getString("note");
                return new Letter(
                        "Несправність обладнання — " + row.getString("equipment"),
                        row.getString("room_name") + " · " + row.getString("equipment")
                                + "\nПеревірку проведено " + row.getString("checked")
                                + " (Київ)\nПеревіряв(-ла) " + row.getString("full_name")
                                + (note == null || note.isBlank()
                                ? "" : "\nОпис несправності: " + note));
            }, selected.plusDays(1).atStartOfDay(KYIV).toOffsetDateTime(),
                selected.atStartOfDay(KYIV).toOffsetDateTime());

        return new Preview(selected, reminder.format(DATE_TIME), checkFor,
                settings.faults(), settings.missed(), faults, missed, applicable);
    }
}