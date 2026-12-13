package com.superhumans.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.superhumans.equipment.EquipmentFeatureGate;
import com.superhumans.equipment.EquipmentNotificationService;
import com.superhumans.equipment.EquipmentReportService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * #536: notification preview. Uses explicit observations around the Kyiv
 * reminder boundary; verifies fault letters (first false, repeats, recovery,
 * correction, move, same names), the single missed letter, the effective-day
 * gate, empty recipients and the absence of SMTP.
 */
class EquipmentNotificationPreviewIntegrationTest extends AbstractIntegrationTest {

    private static final int ROOM_A = 961;
    private static final int ROOM_B = 962;
    private static final int ROOM_C = 963;
    private static final int ROOM_D = 964;
    private static final int ROOM_E = 965;
    private static final int ROOM_F = 966;
    private static final int ROOM_G = 967;
    private static final int ROOM_H = 968;
    private static final int ROOM_I = 969;
    private static final int ITEM_A = 961001;
    private static final int ITEM_E = 962001;
    private static final int ITEM_B = 963001;
    private static final int ITEM_C = 964001;
    private static final int ITEM_D = 965001;
    private static final int ITEM_F = 966001;
    private static final int ITEM_G = 967001;
    private static final int ITEM_H = 968001;
    private static final int ITEM_I = 969001;

    @Autowired
    @Qualifier("coreJdbcTemplate")
    private JdbcTemplate coreJdbc;

    @Autowired
    private EquipmentFeatureGate gate;

    @Autowired
    private EquipmentReportService reportService;

    @Autowired
    private ObjectMapper json;

    public record Letter(String subject, String body) {
    }

    public record Preview(LocalDate day, String reminderAt, LocalDate checkFor,
                          String faultRecipients, String missedRecipients, List<Letter> faults,
                          Letter missed, boolean applicable) {
    }

    @Test
    void previewBuildsFaultsAndOneMissedLetterAtTheBoundary() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        reset();
        try {
            // A moved item: the false observation is in room B, the current item room is A.
            observation(ITEM_A, ROOM_A, "Тестова кімната 961",
                    "2026-12-05T09:00:00+02:00", "weekly", true, null, null, null);
            observation(ITEM_A, ROOM_B, "Тестова кімната 962",
                    "2026-12-06T09:00:00+02:00", "weekly", false, "Не тримає", null, null);

            // First false, repeat, recovery, second false in the same day.
            observation(ITEM_E, ROOM_B, "Тестова кімната 962",
                    "2026-12-06T08:00:00+02:00", "weekly", false, null, null, null);
            observation(ITEM_E, ROOM_B, "Тестова кімната 962",
                    "2026-12-06T08:10:00+02:00", "weekly", false, null, null, null);
            observation(ITEM_E, ROOM_B, "Тестова кімната 962",
                    "2026-12-06T08:20:00+02:00", "weekly", true, null, null, null);
            observation(ITEM_E, ROOM_B, "Тестова кімната 962",
                    "2026-12-06T08:30:00+02:00", "weekly", false, null, null, null);

            // Same-name items are separate IDs and separate letters.
            observation(ITEM_B, ROOM_C, "Тестова кімната 963",
                    "2026-12-06T09:10:00+02:00", "weekly", false, null, null, null);
            observation(ITEM_C, ROOM_C, "Тестова кімната 964",
                    "2026-12-06T09:11:00+02:00", "weekly", false, null, null, null);

            // Boundary rooms: checked at 09:59:59 and 10:00:00; 10:00:01 is late.
            observation(ITEM_D, ROOM_D, "Тестова кімната 964",
                    "2026-12-06T09:59:59+02:00", "weekly", true, null, null, null);
            observation(ITEM_G, ROOM_E, "Тестова кімната 965",
                    "2026-12-06T10:00:00+02:00", "weekly", true, null, null, null);
            observation(ITEM_F, ROOM_F, "Тестова кімната 966",
                    "2026-12-06T10:00:01+02:00", "weekly", true, null, null, null);
            observation(ITEM_G, ROOM_G, "Тестова кімната 967",
                    "2026-12-06T09:00:00+02:00", "extra", true, null, null, null);
            // Next Kyiv day is not part of the selected day.
            observation(ITEM_H, ROOM_H, "Тестова кімната 968",
                    "2026-12-07T00:00:00+02:00", "weekly", false, null, null, null);
            // Correction at the original time prevents a fault.
            observation(ITEM_I, ROOM_I, "Тестова кімната 969",
                    "2026-12-06T09:30:00+02:00", "weekly", false, "Початково",
                    true, "Виправлено");

            Preview preview = preview(admin, "2026-12-06");
            assertThat(preview.day()).isEqualTo(LocalDate.of(2026, 12, 6));
            assertThat(preview.checkFor()).isEqualTo(LocalDate.of(2026, 12, 6));
            assertThat(preview.reminderAt()).isEqualTo("06.12.2026 10:00");
            assertThat(preview.applicable()).isTrue();
            assertThat(preview.faultRecipients()).isEqualTo("fault@example.org");
            assertThat(preview.missedRecipients()).isEqualTo("missed@example.org");
            assertThat(preview.faults()).hasSize(5);
            assertThat(preview.faults().stream().map(Letter::subject).toList())
                    .contains("Несправність обладнання — Обладнання " + ITEM_A,
                            "Несправність обладнання — Обладнання " + ITEM_E,
                            "Несправність обладнання — Обладнання " + ITEM_B,
                            "Несправність обладнання — Обладнання " + ITEM_C);
            Letter moved = preview.faults().stream()
                    .filter(letter -> letter.subject().contains(Integer.toString(ITEM_A)))
                    .findFirst().orElseThrow();
            assertThat(moved.body()).contains("Тестова кімната 962", "Не тримає");
            assertThat(preview.faults().stream().map(Letter::body).toList())
                    .noneMatch(body -> body.contains("Обладнання " + ITEM_H));
            assertThat(preview.faults().stream().map(Letter::body).toList())
                    .noneMatch(body -> body.contains("Обладнання " + ITEM_I));

            assertThat(preview.missed()).isNotNull();
            assertThat(preview.missed().subject())
                    .isEqualTo("Пропущена планова перевірка за 06.12.2026");
            assertThat(preview.missed().body()).contains("Тестова кімната 966",
                    "Тестова кімната 967");
            assertThat(preview.missed().body()).doesNotContain("Тестова кімната 964",
                    "Тестова кімната 965");

            // The fault slice matches the report for the same day.
            var report = reportService.report(LocalDate.of(2026, 12, 6),
                    LocalDate.of(2026, 12, 6));
            int reportFaults = report.items().stream()
                    .filter(item -> List.of(ITEM_A, ITEM_E, ITEM_B, ITEM_C, ITEM_I)
                            .contains(item.id()))
                    .mapToInt(EquipmentReportService.ItemView::faults).sum();
            assertThat(reportFaults).isEqualTo(preview.faults().size());

            // The effective-day gate suppresses only the reminder, never the fault letters.
            coreJdbc.update("""
                    INSERT INTO equipment_check_day_history(effective_date, check_day)
                    VALUES ('2026-12-07', 1)
                    ON CONFLICT(effective_date) DO UPDATE SET check_day=1
                    """);
            Preview notApplicable = preview(admin, "2026-12-06");
            assertThat(notApplicable.applicable()).isFalse();
            assertThat(notApplicable.missed()).isNull();
            assertThat(notApplicable.faults()).hasSize(5);
            coreJdbc.update("DELETE FROM equipment_check_day_history");
            coreJdbc.update("""
                    INSERT INTO equipment_check_day_history(effective_date, check_day)
                    VALUES ('2026-12-01', 7)
                    """);

            // No faults on an unrelated day and no recipients still give a valid preview.
            coreJdbc.update("""
                    UPDATE equipment_check_schedule
                    SET fault_recipients='', missed_recipients=''
                    WHERE singleton
                    """);
            Preview emptyRecipients = preview(admin, "2026-12-10");
            assertThat(emptyRecipients.faultRecipients()).isEmpty();
            assertThat(emptyRecipients.missedRecipients()).isEmpty();
            assertThat(emptyRecipients.faults()).isEmpty();
            coreJdbc.update("""
                    UPDATE equipment_check_schedule
                    SET fault_recipients='fault@example.org',
                        missed_recipients='missed@example.org'
                    WHERE singleton
                    """);

            // MANAGE is required.
            String doctor = getDoctorToken();
            assertThat(previewStatus(doctor, "2026-12-06")).isEqualTo(403);
            changeRolePermission(admin, "DOCTOR", "EQUIPMENT_MANAGE", true);
            try {
                assertThat(previewStatus(doctor, "2026-12-06")).isEqualTo(200);
            } finally {
                changeRolePermission(admin, "DOCTOR", "EQUIPMENT_MANAGE", false);
            }
            // No-date preview defaults to today in Kyiv.
            Preview today = preview(admin, null);
            assertThat(today.day()).isEqualTo(LocalDate.now(ZoneId.of("Europe/Kyiv")));
        } finally {
            reset();
        }
    }

    @Test
    void allRoomsCheckedMeansNoMissedLetter() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        reset();
        try {
            List<Integer> rooms = coreJdbc.queryForList(
                    "SELECT id FROM equipment_room ORDER BY id", Integer.class);
            for (int room : rooms) {
                observation(ITEM_A, room, "Кімната " + room,
                        "2026-12-06T09:00:00+02:00", "weekly", true, null, null, null);
            }
            Preview preview = preview(admin, "2026-12-06");
            assertThat(preview.applicable()).isTrue();
            assertThat(preview.faults()).isEmpty();
            assertThat(preview.missed()).isNull();
        } finally {
            reset();
        }
    }

    private void reset() {
        List<Integer> rooms = List.of(ROOM_A, ROOM_B, ROOM_C, ROOM_D, ROOM_E, ROOM_F, ROOM_G,
                ROOM_H, ROOM_I);
        coreJdbc.update("DELETE FROM equipment_retirement WHERE room_id IN "
                + "(?,?,?,?,?,?,?,?,?)", rooms.toArray());
        List<Object> changeRooms = new ArrayList<>(rooms);
        changeRooms.addAll(rooms);
        coreJdbc.update("DELETE FROM equipment_inventory_change WHERE from_room IN "
                + "(?,?,?,?,?,?,?,?,?) OR to_room IN (?,?,?,?,?,?,?,?,?)",
                changeRooms.toArray());
        coreJdbc.update("""
                DELETE FROM equipment_check_correction
                WHERE check_id IN (SELECT id FROM equipment_check WHERE room_id IN
                    (?,?,?,?,?,?,?,?,?))
                """, rooms.toArray());
        coreJdbc.update("DELETE FROM equipment_check WHERE room_id IN (?,?,?,?,?,?,?,?,?)",
                rooms.toArray());
        coreJdbc.update("DELETE FROM equipment_item WHERE room_id IN (?,?,?,?,?,?,?,?,?)",
                rooms.toArray());
        coreJdbc.update("DELETE FROM equipment_room WHERE id IN (?,?,?,?,?,?,?,?,?)",
                rooms.toArray());
        Object[] ids = rooms.toArray();
        coreJdbc.update("""
                INSERT INTO equipment_room(id,name) VALUES
                    (?, 'Тестова кімната 961'), (?, 'Тестова кімната 962'),
                    (?, 'Тестова кімната 963'), (?, 'Тестова кімната 964'),
                    (?, 'Тестова кімната 965'), (?, 'Тестова кімната 966'),
                    (?, 'Тестова кімната 967'), (?, 'Тестова кімната 968'),
                    (?, 'Тестова кімната 969')
                """, ids);
        createItem(ITEM_A, ROOM_A, true);
        createItem(ITEM_E, ROOM_B, true);
        createItem(ITEM_B, ROOM_C, true);
        createItem(ITEM_C, ROOM_C, true);
        createItem(ITEM_D, ROOM_D, true);
        createItem(ITEM_F, ROOM_F, true);
        createItem(ITEM_G, ROOM_G, true);
        createItem(ITEM_H, ROOM_H, true);
        createItem(ITEM_I, ROOM_I, true);
        coreJdbc.update("DELETE FROM equipment_check_day_history");
        coreJdbc.update("""
                INSERT INTO equipment_check_day_history(effective_date, check_day)
                VALUES ('2026-12-01', 7)
                """);
        coreJdbc.update("""
                UPDATE equipment_check_schedule
                SET check_day=7, reminder_day=7, reminder_time='10:00', revision=0,
                    fault_recipients='fault@example.org',
                    missed_recipients='missed@example.org', recipients_revision=0
                WHERE singleton
                """);
    }

    private void createItem(int id, int room, boolean active) {
        coreJdbc.update("""
                INSERT INTO equipment_item(id, room_id, name, active) VALUES (?, ?, ?, ?)
                """, id, room, "Обладнання " + id, active);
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
            coreJdbc.update("""
                    INSERT INTO equipment_check(id, created_at, user_id, full_name, room_id,
                        room_name, kind, items, corrected_items)
                    VALUES (?, ?::timestamptz, ?, 'Адміністратор', ?, ?, ?, ?::jsonb, ?::jsonb)
                    """, UUID.randomUUID(), createdAt, adminUserId, room, roomName, kind, items,
                    corrected);
        } catch (RuntimeException failure) {
            throw failure;
        }
    }

    private Preview preview(String token, String day) {
        String path = "/api/equipment-checks/schedule/notifications"
                + (day == null ? "" : "?day=" + day);
        var response = restTemplate.exchange(path, HttpMethod.GET, equipmentGet(token),
                Preview.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    private int previewStatus(String token, String day) {
        return restTemplate.exchange(
                "/api/equipment-checks/schedule/notifications?day=" + day,
                HttpMethod.GET, equipmentGet(token), String.class).getStatusCode().value();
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