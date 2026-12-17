package com.superhumans.equipment;

import com.superhumans.exception.BadRequestException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Three independent report slices (#534):
 * <ul>
 *   <li>current equipment state from the latest observation (corrections apply
 *       to the original inspection time);</li>
 *   <li>new fault transitions inside the selected Kyiv interval;</li>
 *   <li>weekly plan fulfilment per room, built from the effective check-day
 *       history and the first weekly check in each {@code [due, next_due)}
 *       window.</li>
 * </ul>
 * All observations are read in one pass; the timeline endpoint reuses the same
 * corrected snapshot.
 */
@Service
public class EquipmentReportService {

    private static final ZoneId KYIV = ZoneId.of("Europe/Kyiv");

    private static final String OBSERVATIONS = """
            WITH observations AS (
              SELECT c.id, c.created_at, c.room_name, c.full_name,
                  (x->>'id')::integer AS item,
                  (x->>'ok')::boolean AS ok,
                  x->>'note' AS note
              FROM equipment_check c
              CROSS JOIN LATERAL jsonb_array_elements(
                  COALESCE(c.corrected_items, c.items)) x
            )
            """;

    public record ItemView(int id, String name, boolean active, String room, Boolean ok,
                           String note, String checked, String since, int faults) {
    }

    public record PlanView(String day, String room, boolean done, Boolean late, String checked,
                           boolean today) {
    }

    public record ReportView(List<ItemView> items, List<PlanView> mondays) {
    }

    public record TimelineView(Boolean ok, String note, String room, String inspector,
                               String time) {
    }

    private final JdbcTemplate coreJdbc;
    private final Clock clock;

    public EquipmentReportService(@Qualifier("coreJdbcTemplate") JdbcTemplate coreJdbc,
                                  Clock clock) {
        this.coreJdbc = coreJdbc;
        this.clock = clock;
    }

    public ReportView report(LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from)) {
            throw new BadRequestException("Некоректний період звіту");
        }
        LocalDate today = LocalDate.ofInstant(clock.instant(), KYIV);
        Timestamp now = Timestamp.from(clock.instant());
        List<ItemView> items = coreJdbc.query(OBSERVATIONS + """
                , ordered AS (
                  SELECT *, lag(ok) OVER (PARTITION BY item ORDER BY created_at, id) AS prior
                  FROM observations
                ), transitions AS (
                  SELECT * FROM ordered WHERE prior IS DISTINCT FROM ok
                ), latest AS (
                  SELECT DISTINCT ON (item) * FROM ordered
                  ORDER BY item, created_at DESC, id DESC
                ), states AS (
                  SELECT DISTINCT ON (item) item, created_at FROM transitions
                  ORDER BY item, created_at DESC, id DESC
                ), faults AS (
                  SELECT item, count(*) AS total FROM transitions WHERE NOT ok
                    AND created_at >= (?::date::timestamp AT TIME ZONE 'Europe/Kyiv')
                    AND created_at < ((?::date + 1)::timestamp AT TIME ZONE 'Europe/Kyiv')
                  GROUP BY item
                )
                SELECT e.id, e.name, e.active, r.name AS room, l.ok, l.note,
                    to_char(l.created_at AT TIME ZONE 'Europe/Kyiv',
                        'DD.MM.YYYY HH24:MI') AS checked,
                    to_char(s.created_at AT TIME ZONE 'Europe/Kyiv',
                        'DD.MM.YYYY HH24:MI') AS since,
                    COALESCE(f.total, 0) AS faults
                FROM equipment_item e
                JOIN equipment_room r ON r.id = e.room_id
                LEFT JOIN latest l ON l.item = e.id
                LEFT JOIN states s ON s.item = e.id
                LEFT JOIN faults f ON f.item = e.id
                WHERE e.active OR f.total > 0
                ORDER BY r.id, e.id
                """, (row, number) -> new ItemView(
                row.getInt("id"),
                row.getString("name"),
                row.getBoolean("active"),
                row.getString("room"),
                row.getObject("ok", Boolean.class),
                row.getString("note"),
                row.getString("checked"),
                row.getString("since"),
                row.getInt("faults")), from, to);

        List<PlanView> plan = coreJdbc.query("""
                WITH bounds AS (
                  SELECT (min(created_at) AT TIME ZONE 'Europe/Kyiv')::date AS first_entry,
                      ?::date AS start,
                      least(?::date, ?::date) AS finish,
                      ?::date AS today,
                      ?::timestamptz AS now
                  FROM equipment_check
                  HAVING count(*) > 0
                ), planned AS (
                  SELECT day::date AS due,
                      lead(day::date) OVER (ORDER BY day) AS next_due
                  FROM bounds
                  CROSS JOIN LATERAL generate_series(
                      greatest(start, first_entry - 7)::timestamp,
                      (finish + 14)::timestamp,
                      interval '1 day') day
                  WHERE extract(isodow FROM day) = COALESCE((
                      SELECT check_day FROM equipment_check_day_history
                      WHERE effective_date <= day::date
                      ORDER BY effective_date DESC LIMIT 1), 1)
                )
                SELECT to_char(p.due, 'DD.MM.YYYY') AS day, r.name AS room,
                    c.checked IS NOT NULL AS done,
                    (c.checked AT TIME ZONE 'Europe/Kyiv')::date > p.due AS late,
                    to_char(c.checked AT TIME ZONE 'Europe/Kyiv',
                        'DD.MM.YYYY HH24:MI') AS checked,
                    p.due = b.today AS today
                FROM planned p
                CROSS JOIN bounds b
                CROSS JOIN equipment_room r
                LEFT JOIN LATERAL (
                    SELECT min(created_at) AS checked FROM equipment_check
                    WHERE room_id = r.id AND kind = 'weekly' AND created_at <= b.now
                      AND created_at >= (p.due::timestamp AT TIME ZONE 'Europe/Kyiv')
                      AND created_at < (p.next_due::timestamp AT TIME ZONE 'Europe/Kyiv')
                ) c ON true
                WHERE p.due BETWEEN b.start AND b.finish
                  AND p.next_due > b.first_entry
                ORDER BY p.due DESC, r.id
                """, (row, number) -> new PlanView(
                row.getString("day"),
                row.getString("room"),
                row.getBoolean("done"),
                row.getObject("late", Boolean.class),
                row.getString("checked"),
                row.getBoolean("today")), from, to, today, today, now);

        return new ReportView(items, plan);
    }

    public List<TimelineView> timeline(int item) {
        if (item <= 0) {
            throw new BadRequestException("Некоректний номер обладнання");
        }
        return coreJdbc.query(OBSERVATIONS + """
                SELECT ok, note, room_name AS room, full_name AS inspector,
                    to_char(created_at AT TIME ZONE 'Europe/Kyiv',
                        'DD.MM.YYYY HH24:MI') AS time
                FROM observations
                WHERE item = ?
                ORDER BY created_at ASC, id ASC
                """, (row, number) -> new TimelineView(
                row.getObject("ok", Boolean.class),
                row.getString("note"),
                row.getString("room"),
                row.getString("inspector"),
                row.getString("time")), item);
    }
}