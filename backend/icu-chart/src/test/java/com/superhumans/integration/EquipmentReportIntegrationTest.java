package com.superhumans.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.superhumans.equipment.EquipmentFeatureGate;
import com.superhumans.equipment.EquipmentReportService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * #534: report slices. Creates explicit observations so the three time slices
 * (current state, period fault transitions, weekly plans) are deterministic;
 * the frontend control example (1/3/1/2) is covered by the UI tests.
 */
class EquipmentReportIntegrationTest extends AbstractIntegrationTest {

    @TestConfiguration
    static class ReportTime {
        @Bean
        @Primary
        EquipmentReportService fixedDateReport(@Qualifier("coreJdbcTemplate") JdbcTemplate jdbc) {
            // Only the report sees the fixture Sunday. Authentication keeps the real clock.
            Clock sunday = Clock.fixed(Instant.parse("2026-12-13T10:00:00Z"), ZoneId.of("Europe/Kyiv"));
            return new EquipmentReportService(jdbc, sunday);
        }
    }

    private static final int ROOM_A = 981;
    private static final int ROOM_B = 982;
    private static final int ROOM_C = 983;
    private static final int ROOM_D = 984;
    private static final int ITEM_A = 981001;
    private static final int ITEM_E = 981002;
    private static final int ITEM_F = 981003;
    private static final int ITEM_B = 982001;
    private static final int ITEM_C = 983001;
    private static final int ITEM_D = 984001;

    @Autowired
    @Qualifier("coreJdbcTemplate")
    private JdbcTemplate coreJdbc;

    @Autowired
    private EquipmentFeatureGate gate;

    @Autowired
    private ObjectMapper json;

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

    @Test
    void currentStateAndPeriodFaultsUseTheWholeCorrectedHistory() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        seedBase();
        try {
            observation(ITEM_A, ROOM_A, "Тестова кімната 981",
                    "2026-10-31T10:00:00+03:00", "weekly", false, null, null, null);
            observation(ITEM_A, ROOM_B, "Тестова кімната 982",
                    "2026-11-02T10:00:00+02:00", "weekly", true, null, null, null);
            observation(ITEM_A, ROOM_B, "Тестова кімната 982",
                    "2026-11-03T10:00:00+02:00", "weekly", false, "Не тримає", null, null);

            observation(ITEM_E, ROOM_A, "Тестова кімната 981",
                    "2026-11-01T10:00:00+02:00", "weekly", false, null, null, null);
            observation(ITEM_E, ROOM_A, "Тестова кімната 981",
                    "2026-11-02T10:00:00+02:00", "weekly", false, null, null, null);
            observation(ITEM_E, ROOM_A, "Тестова кімната 981",
                    "2026-11-03T10:00:00+02:00", "weekly", true, null, null, null);
            observation(ITEM_E, ROOM_A, "Тестова кімната 981",
                    "2026-11-04T10:00:00+02:00", "weekly", false, null, null, null);

            observation(ITEM_C, ROOM_C, "Тестова кімната 983",
                    "2026-11-10T10:00:00+02:00", "weekly", false, null, null, null);
            observation(ITEM_C, ROOM_C, "Тестова кімната 983",
                    "2026-11-11T10:00:00+02:00", "weekly", false, null, null, null);
            observation(ITEM_D, ROOM_D, "Тестова кімната 984",
                    "2026-10-01T10:00:00+03:00", "weekly", false, null, null, null);
            // The original false is corrected to true at the original time.
            observation(ITEM_F, ROOM_A, "Тестова кімната 981",
                    "2026-11-05T10:00:00+02:00", "weekly", false, "Початково",
                    true, "Виправлено");

            ReportView report = report(admin, "2026-11-01", "2026-11-30");
            ItemView a = item(report, ITEM_A);
            assertThat(a.faults()).isEqualTo(1);
            assertThat(a.ok()).isFalse();
            assertThat(a.since()).isEqualTo("03.11.2026 10:00");
            assertThat(a.checked()).isEqualTo("03.11.2026 10:00");
            assertThat(a.note()).isEqualTo("Не тримає");
            assertThat(a.room()).isEqualTo("Тестова кімната 981");

            ItemView e = item(report, ITEM_E);
            assertThat(e.faults()).isEqualTo(2);
            assertThat(e.ok()).isFalse();
            assertThat(e.since()).isEqualTo("04.11.2026 10:00");

            ItemView b = item(report, ITEM_B);
            assertThat(b.active()).isTrue();
            assertThat(b.ok()).isNull();
            assertThat(b.checked()).isNull();
            assertThat(b.since()).isNull();
            assertThat(b.faults()).isZero();

            ItemView c = item(report, ITEM_C);
            assertThat(c.active()).isFalse();
            assertThat(c.faults()).isEqualTo(1);
            assertThat(c.ok()).isFalse();

            assertThat(report.items()).noneMatch(item -> item.id() == ITEM_D);
            ItemView f = item(report, ITEM_F);
            assertThat(f.ok()).isTrue();
            assertThat(f.note()).isEqualTo("Виправлено");
            assertThat(f.faults()).isZero();

            List<TimelineView> timeline = timeline(admin, ITEM_A);
            assertThat(timeline).hasSize(3);
            assertThat(timeline.get(0).ok()).isFalse();
            assertThat(timeline.get(0).room()).isEqualTo("Тестова кімната 981");
            assertThat(timeline.get(1).ok()).isTrue();
            assertThat(timeline.get(1).room()).isEqualTo("Тестова кімната 982");
            assertThat(timeline.get(2).ok()).isFalse();
            assertThat(timeline.get(2).inspector()).isEqualTo("Адміністратор");
            assertThat(timeline.get(2).time()).isEqualTo("03.11.2026 10:00");

            // A later period has no new E transitions but keeps the current false state.
            ReportView later = report(admin, "2026-11-05", "2026-11-30");
            assertThat(item(later, ITEM_E).faults()).isZero();
            assertThat(item(later, ITEM_E).ok()).isFalse();

            // HISTORY/admin only; a reader without it gets 403.
            String doctor = getDoctorToken();
            assertThat(reportStatus(doctor, "2026-11-01", "2026-11-30")).isEqualTo(403);
            changeRolePermission(admin, "DOCTOR", "EQUIPMENT_HISTORY", true);
            try {
                assertThat(reportStatus(doctor, "2026-11-01", "2026-11-30")).isEqualTo(200);
            } finally {
                changeRolePermission(admin, "DOCTOR", "EQUIPMENT_HISTORY", false);
            }
            assertThat(reportStatus(admin, "2026-11-30", "2026-11-01")).isEqualTo(400);

            assertThat(reportAuditCount()).isGreaterThanOrEqualTo(2);
        } finally {
            resetRooms();
        }
    }

    @Test
    void weeklyPlanUsesEffectiveDaysAndTheNextWindow() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        seedBase();
        coreJdbc.update("DELETE FROM equipment_check_day_history");
        coreJdbc.update("""
                INSERT INTO equipment_check_day_history(effective_date, check_day)
                VALUES ('2026-12-01', 7)
                """);
        try {
            // First journal entry in November; extra checks never close a plan.
            observation(ITEM_A, ROOM_A, "Тестова кімната 981",
                    "2026-11-01T10:00:00+02:00", "weekly", true, null, null, null);
            observation(ITEM_A, ROOM_A, "Тестова кімната 981",
                    "2026-12-08T10:00:00+02:00", "extra", true, null, null, null);
            observation(ITEM_B, ROOM_B, "Тестова кімната 982",
                    "2026-12-08T10:00:00+02:00", "weekly", true, null, null, null);
            observation(ITEM_C, ROOM_C, "Тестова кімната 983",
                    "2026-12-06T10:00:00+02:00", "weekly", true, null, null, null);

            // Before the effective change the plan uses Monday.
            ReportView november = report(admin, "2026-11-20", "2026-11-30");
            List<PlanView> novemberA = november.mondays().stream()
                    .filter(row -> row.room().equals("Тестова кімната 981")).toList();
            assertThat(novemberA).extracting(PlanView::day)
                    .containsExactly("30.11.2026", "23.11.2026");

            // After 01.12 the plan uses Sunday; 06.12 is on time, 08.12 is late,
            // the extra check does not close 981, and 13.12 waits for today.
            ReportView december = report(admin, "2026-12-01", "2026-12-13");
            List<PlanView> planA = december.mondays().stream()
                    .filter(row -> row.room().equals("Тестова кімната 981")).toList();
            List<PlanView> planB = december.mondays().stream()
                    .filter(row -> row.room().equals("Тестова кімната 982")).toList();
            List<PlanView> planC = december.mondays().stream()
                    .filter(row -> row.room().equals("Тестова кімната 983")).toList();

            PlanView aPast = planA.stream().filter(row -> row.day().equals("06.12.2026"))
                    .findFirst().orElseThrow();
            PlanView aToday = planA.stream().filter(row -> row.day().equals("13.12.2026"))
                    .findFirst().orElseThrow();
            assertThat(aPast.done()).isFalse();
            assertThat(aPast.late()).isNull();
            assertThat(aPast.today()).isFalse();
            assertThat(aToday.done()).isFalse();
            assertThat(aToday.today()).isTrue();

            PlanView bPast = planB.stream().filter(row -> row.day().equals("06.12.2026"))
                    .findFirst().orElseThrow();
            assertThat(bPast.done()).isTrue();
            assertThat(bPast.late()).isTrue();
            assertThat(bPast.checked()).isEqualTo("08.12.2026 10:00");
            assertThat(planB.stream().filter(row -> row.day().equals("13.12.2026"))
                    .findFirst().orElseThrow().today()).isTrue();

            PlanView cPast = planC.stream().filter(row -> row.day().equals("06.12.2026"))
                    .findFirst().orElseThrow();
            assertThat(cPast.done()).isTrue();
            assertThat(cPast.late()).isFalse();

            // A period before the first journal entry has no invented missed weeks.
            ReportView empty = report(admin, "2026-10-01", "2026-10-02");
            assertThat(empty.mondays().stream()
                    .filter(row -> row.room().startsWith("Тестова кімната "))).isEmpty();
        } finally {
            coreJdbc.update("DELETE FROM equipment_check_day_history");
            resetRooms();
        }
    }

    private void seedBase() {
        resetRooms();
        createItem(ITEM_A, ROOM_A, "Апарат A", true);
        createItem(ITEM_E, ROOM_A, "Апарат E", true);
        createItem(ITEM_F, ROOM_A, "Коригований", true);
        createItem(ITEM_B, ROOM_B, "Спільна назва", true);
        createItem(ITEM_C, ROOM_C, "Спільна назва", false);
        createItem(ITEM_D, ROOM_D, "Виведений без подій", false);
    }

    private void resetRooms() {
        List<Integer> rooms = List.of(ROOM_A, ROOM_B, ROOM_C, ROOM_D);
        coreJdbc.update("DELETE FROM equipment_retirement WHERE room_id IN (?,?,?,?)",
                ROOM_A, ROOM_B, ROOM_C, ROOM_D);
        coreJdbc.update("DELETE FROM equipment_inventory_change WHERE from_room IN (?,?,?,?) "
                        + "OR to_room IN (?,?,?,?)", ROOM_A, ROOM_B, ROOM_C, ROOM_D,
                ROOM_A, ROOM_B, ROOM_C, ROOM_D);
        coreJdbc.update("""
                DELETE FROM equipment_check_correction
                WHERE check_id IN (SELECT id FROM equipment_check WHERE room_id IN (?,?,?,?))
                """, ROOM_A, ROOM_B, ROOM_C, ROOM_D);
        coreJdbc.update("DELETE FROM equipment_check WHERE room_id IN (?,?,?,?)",
                ROOM_A, ROOM_B, ROOM_C, ROOM_D);
        coreJdbc.update("DELETE FROM equipment_item WHERE room_id IN (?,?,?,?)",
                ROOM_A, ROOM_B, ROOM_C, ROOM_D);
        coreJdbc.update("DELETE FROM equipment_room WHERE id IN (?,?,?,?)",
                ROOM_A, ROOM_B, ROOM_C, ROOM_D);
        coreJdbc.update("""
                INSERT INTO equipment_room(id,name) VALUES
                    (?, 'Тестова кімната 981'), (?, 'Тестова кімната 982'),
                    (?, 'Тестова кімната 983'), (?, 'Тестова кімната 984')
                """, ROOM_A, ROOM_B, ROOM_C, ROOM_D);
    }

    private void createItem(int id, int room, String name, boolean active) {
        coreJdbc.update("""
                INSERT INTO equipment_item(id, room_id, name, active) VALUES (?, ?, ?, ?)
                """, id, room, name, active);
    }

    private void observation(int item, int room, String roomName, String createdAt, String kind,
                             boolean ok, String note, Boolean correctedOk, String correctedNote) {
        try {
            Map<String, Object> itemMap = new LinkedHashMap<>();
            itemMap.put("id", item);
            itemMap.put("name", "Обладнання " + item);
            itemMap.put("ok", ok);
            itemMap.put("note", note);
            String items = json.writeValueAsString(List.of(itemMap));
            String corrected = null;
            if (correctedOk != null) {
                Map<String, Object> correctedMap = new LinkedHashMap<>(itemMap);
                correctedMap.put("ok", correctedOk);
                correctedMap.put("note", correctedNote);
                corrected = json.writeValueAsString(List.of(correctedMap));
            }
            getAdminToken();
            Long actor = adminUserId;
            coreJdbc.update("""
                    INSERT INTO equipment_check(id, created_at, user_id, full_name, room_id,
                        room_name, kind, items, corrected_items)
                    VALUES (?, ?::timestamptz, ?, 'Адміністратор', ?, ?, ?, ?::jsonb, ?::jsonb)
                    """, UUID.randomUUID(), createdAt, actor, room, roomName, kind, items, corrected);
        } catch (RuntimeException failure) {
            throw failure;
        }
    }

    private ReportView report(String token, String from, String to) {
        var response = restTemplate.exchange(
                "/api/equipment-checks/report?from=" + from + "&to=" + to,
                HttpMethod.GET, equipmentGet(token), ReportView.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    private int reportStatus(String token, String from, String to) {
        return restTemplate.exchange(
                "/api/equipment-checks/report?from=" + from + "&to=" + to,
                HttpMethod.GET, equipmentGet(token), String.class).getStatusCode().value();
    }

    private List<TimelineView> timeline(String token, int item) {
        var response = restTemplate.exchange(
                "/api/equipment-checks/report/" + item + "/timeline",
                HttpMethod.GET, equipmentGet(token), TimelineView[].class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody() == null ? List.of() : Arrays.asList(response.getBody());
    }

    private ItemView item(ReportView report, int item) {
        return report.items().stream().filter(row -> row.id() == item).findFirst().orElseThrow();
    }

    private int reportAuditCount() {
        Integer value = coreJdbc.queryForObject("""
                SELECT COUNT(*) FROM audit_events
                WHERE action='platform.equipment.report.view'
                """, Integer.class);
        return value == null ? 0 : value;
    }

    private HttpEntity<Void> equipmentGet(String token) {
        return new HttpEntity<>(null, equipmentHeaders(token));
    }

    private HttpHeaders equipmentHeaders(String token) {
        HttpHeaders headers = authHeaders(token);
        headers.set("X-Equipment-Build-Sha", gate.buildSha());
        return headers;
    }

    private void changeRolePermission(String admin, String role, String code, boolean granted) {
        var response = restTemplate.exchange("/api/admin/permissions", HttpMethod.PUT,
                authEntity(Map.of("role", role, "permissionCode", code, "granted", granted),
                        admin), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}
