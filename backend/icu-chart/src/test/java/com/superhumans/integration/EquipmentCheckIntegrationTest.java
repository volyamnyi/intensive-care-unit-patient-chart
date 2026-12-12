package com.superhumans.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.superhumans.equipment.EquipmentFeatureGate;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * #526: catalogue + immutable checklist snapshots. Covers weekly/extra
 * validation, UUID idempotency, inventory changes after the snapshot,
 * concurrent identical creates, boundaries and permission separation.
 */
class EquipmentCheckIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    @Qualifier("coreJdbcTemplate")
    private JdbcTemplate coreJdbc;

    @Autowired
    private EquipmentFeatureGate gate;

    @Autowired
    private ObjectMapper json;

    private static final String HISTORY_PREFIX = "52800000-0000-4000-8000-";

    public record CatalogView(int room, String location, int id, String name) {
    }

    public record HistoryView(String id, String location, String inspector, String kind, String time,
                              int revision, String items) {
    }

    @Test
    void weeklyCheckKeepsItsSnapshotAndReplaysWithoutDuplicates() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        List<CatalogView> roomItems = catalog(admin).stream()
                .filter(item -> item.room() == 1).toList();
        assertThat(roomItems).isNotEmpty();
        UUID checkId = UUID.randomUUID();
        Map<String, Object> body = submission(checkId, 1, "weekly",
                allAnswers(roomItems), Map.of());
        String originalName = roomItems.get(0).name();

        try {
            assertThat(post(admin, body)).isEqualTo(204);
            assertThat(checkCount(checkId)).isEqualTo(1);
            assertThat(auditCount(checkId)).isEqualTo(1);

            JsonNode items = snapshot(checkId);
            assertThat(items.size()).isEqualTo(roomItems.size());
            assertThat(items.get(0).get("name").asText()).isEqualTo(originalName);
            assertThat(items.get(0).get("ok").asBoolean()).isTrue();
            assertThat(items.get(0).get("note").isNull()).isTrue();

            // Identical replay: no second row and no second event.
            assertThat(post(admin, body)).isEqualTo(204);
            assertThat(checkCount(checkId)).isEqualTo(1);
            assertThat(auditCount(checkId)).isEqualTo(1);

            // A different payload with the same UUID is rejected.
            Map<Integer, Boolean> changed = new LinkedHashMap<>(allAnswers(roomItems));
            changed.put(roomItems.get(0).id(), false);
            assertThat(post(admin, submission(checkId, 1, "weekly", changed, Map.of())))
                    .isEqualTo(400);
            assertThat(checkCount(checkId)).isEqualTo(1);

            // A historical snapshot survives a later inventory rename and move.
            coreJdbc.update("UPDATE equipment_item SET name=? WHERE id=?",
                    "Перейменовано після перевірки", roomItems.get(0).id());
            coreJdbc.update("UPDATE equipment_item SET room_id=2 WHERE id=?", roomItems.get(0).id());
            assertThat(post(admin, body)).isEqualTo(204);
            assertThat(snapshot(checkId).get(0).get("name").asText()).isEqualTo(originalName);

            // Another user cannot claim the same UUID or read its content.
            String nurse = getNurseToken();
            changeRolePermission(admin, "NURSE", "EQUIPMENT_CHECK", true);
            try {
                assertThat(post(nurse, body)).isEqualTo(400);
            } finally {
                changeRolePermission(admin, "NURSE", "EQUIPMENT_CHECK", false);
            }
        } finally {
            coreJdbc.update("UPDATE equipment_item SET room_id=1 WHERE id=?", roomItems.get(0).id());
            coreJdbc.update("UPDATE equipment_item SET name=? WHERE id=?", originalName,
                    roomItems.get(0).id());
            coreJdbc.update("DELETE FROM equipment_check WHERE id=?", checkId);
        }
    }

    @Test
    void extraCheckStoresNotesAndBoundariesAreEnforced() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        List<CatalogView> roomItems = catalog(admin).stream()
                .filter(item -> item.room() == 1).toList();
        int first = roomItems.get(0).id();
        int second = roomItems.get(1).id();
        UUID extraId = UUID.randomUUID();
        UUID longNoteId = UUID.randomUUID();
        List<UUID> created = new ArrayList<>(List.of(extraId, longNoteId));

        try {
            Map<String, Object> extra = submission(extraId, 1, "extra",
                    new LinkedHashMap<>(Map.of(first, true, second, false)),
                    Map.of(second, "  несправно  "));
            assertThat(post(admin, extra)).isEqualTo(204);
            JsonNode items = snapshot(extraId);
            assertThat(items.size()).isEqualTo(2);
            assertThat(items.get(0).get("id").asInt()).isEqualTo(first);
            assertThat(items.get(1).get("ok").asBoolean()).isFalse();
            assertThat(items.get(1).get("note").asText()).isEqualTo("несправно");

            assertThat(post(admin, submission(UUID.randomUUID(), 1, "weekly",
                    Map.of(), Map.of()))).isEqualTo(400);
            Map<Integer, Boolean> missingOne = new LinkedHashMap<>(allAnswers(roomItems));
            missingOne.remove(first);
            assertThat(post(admin, submission(UUID.randomUUID(), 1, "weekly",
                    missingOne, Map.of()))).isEqualTo(400);
            Map<Integer, Boolean> foreign = new LinkedHashMap<>(allAnswers(roomItems));
            foreign.put(999999, true);
            assertThat(post(admin, submission(UUID.randomUUID(), 1, "weekly",
                    foreign, Map.of()))).isEqualTo(400);
            assertThat(post(admin, submission(UUID.randomUUID(), 1, "extra",
                    Map.of(), Map.of()))).isEqualTo(400);
            Map<String, Object> noId = new LinkedHashMap<>();
            noId.put("room", 1);
            noId.put("kind", "extra");
            noId.put("answers", Map.of(first, true));
            assertThat(post(admin, noId)).isEqualTo(400);

            Map<Integer, Boolean> tooMany = new HashMap<>();
            for (int i = 0; i < 501; i++) {
                tooMany.put(i, true);
            }
            assertThat(post(admin, submission(UUID.randomUUID(), 1, "extra",
                    tooMany, Map.of()))).isEqualTo(400);
            assertThat(post(admin, submission(UUID.randomUUID(), 1, "monthly",
                    Map.of(first, true), Map.of()))).isEqualTo(400);
            assertThat(post(admin, submission(UUID.randomUUID(), 0, "extra",
                    Map.of(first, true), Map.of()))).isEqualTo(400);
            assertThat(post(admin, submission(UUID.randomUUID(), 1, "extra",
                    Map.of(first, true), Map.of(first, "опис для справної позиції"))))
                    .isEqualTo(400);
            assertThat(post(admin, submission(UUID.randomUUID(), 1, "extra",
                    Map.of(first, false), Map.of(first, "   ")))).isEqualTo(400);
            assertThat(post(admin, submission(UUID.randomUUID(), 1, "extra",
                    Map.of(first, false), Map.of(first, "x".repeat(1001))))).isEqualTo(400);

            Map<String, Object> longNote = submission(longNoteId, 1, "extra",
                    Map.of(first, false), Map.of(first, "x".repeat(1000)));
            assertThat(post(admin, longNote)).isEqualTo(204);
            assertThat(snapshot(longNoteId).get(0).get("note").asText()).hasSize(1000);
        } finally {
            for (UUID id : created) {
                coreJdbc.update("DELETE FROM equipment_check WHERE id=?", id);
            }
        }
    }

    @Test
    void weeklyCheckAcceptsFiveHundredPositionsAndRejectsFiveHundredOne() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        UUID checkId = UUID.randomUUID();
        List<Object[]> rows = new ArrayList<>();
        Map<Integer, Boolean> answers = new LinkedHashMap<>();
        for (int i = 0; i < 500; i++) {
            rows.add(new Object[]{998000 + i, 998, "Позиція " + i});
            answers.put(998000 + i, true);
        }
        coreJdbc.update("DELETE FROM equipment_item WHERE room_id=998");
        coreJdbc.update("DELETE FROM equipment_room WHERE id=998");
        coreJdbc.update("INSERT INTO equipment_room(id,name) VALUES (998,'Великий кабінет')");
        coreJdbc.batchUpdate("INSERT INTO equipment_item(id,room_id,name) VALUES (?,?,?)", rows);
        try {
            assertThat(post(admin, submission(checkId, 998, "weekly", answers, Map.of())))
                    .isEqualTo(204);
            assertThat(snapshot(checkId).size()).isEqualTo(500);

            answers.put(998500, true);
            assertThat(post(admin, submission(UUID.randomUUID(), 998, "weekly", answers, Map.of())))
                    .isEqualTo(400);
        } finally {
            coreJdbc.update("DELETE FROM equipment_check WHERE id=?", checkId);
            coreJdbc.update("DELETE FROM equipment_item WHERE room_id=998");
            coreJdbc.update("DELETE FROM equipment_room WHERE id=998");
        }
    }

    @Test
    void concurrentIdenticalCreateStoresOneFact() throws Exception {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        List<CatalogView> roomItems = catalog(admin).stream()
                .filter(item -> item.room() == 1).toList();
        UUID checkId = UUID.randomUUID();
        Map<String, Object> body = submission(checkId, 1, "weekly",
                allAnswers(roomItems), Map.of());
        try {
            List<Integer> statuses = concurrentPost(admin, body);
            assertThat(statuses).containsExactly(204, 204);
            assertThat(checkCount(checkId)).isEqualTo(1);
            assertThat(auditCount(checkId)).isEqualTo(1);
        } finally {
            coreJdbc.update("DELETE FROM equipment_check WHERE id=?", checkId);
        }
    }

    @Test
    void permissionsSeparateCheckAndHistoryFromManageAndCorrect() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        String doctor = getDoctorToken();
        String hod = getHodToken();
        List<CatalogView> roomItems = catalog(admin).stream()
                .filter(item -> item.room() == 1).toList();
        UUID doctorCheck = UUID.randomUUID();
        UUID hodCheck = UUID.randomUUID();
        changeRolePermission(admin, "DOCTOR", "EQUIPMENT_CHECK", true);
        changeRolePermission(admin, "HEAD_OF_DEPARTMENT", "EQUIPMENT_MANAGE", true);
        try {
            assertThat(catalogStatus(doctor)).isEqualTo(200);
            assertThat(post(doctor, submission(doctorCheck, 1, "extra",
                    Map.of(roomItems.get(0).id(), true), Map.of()))).isEqualTo(204);
            // Filling checklists never opens the journal.
            assertThat(historyStatus(doctor, todayKyiv(), todayKyiv())).isEqualTo(403);

            coreJdbc.update("DELETE FROM equipment_item WHERE id=999001");
            coreJdbc.update("DELETE FROM equipment_room WHERE id=999");
            coreJdbc.update("INSERT INTO equipment_room(id,name) VALUES (999,'Порожній кабінет')");
            coreJdbc.update("INSERT INTO equipment_item(id,room_id,name,active) "
                    + "VALUES (999001,999,'Неактивна позиція',FALSE)");
            try {
                assertThat(catalog(admin)).noneMatch(item -> item.room() == 999);
            } finally {
                coreJdbc.update("DELETE FROM equipment_item WHERE id=999001");
                coreJdbc.update("DELETE FROM equipment_room WHERE id=999");
            }
            // MANAGE alone does not open the checklist.
            assertThat(catalogStatus(hod)).isEqualTo(403);
            assertThat(post(hod, submission(hodCheck, 1, "extra",
                    Map.of(roomItems.get(0).id(), true), Map.of()))).isEqualTo(403);
            assertThat(historyStatus(hod, todayKyiv(), todayKyiv())).isEqualTo(403);

            changeRolePermission(admin, "HEAD_OF_DEPARTMENT", "EQUIPMENT_MANAGE", false);
            changeRolePermission(admin, "HEAD_OF_DEPARTMENT", "EQUIPMENT_CORRECT", true);
            assertThat(post(hod, submission(hodCheck, 1, "extra",
                    Map.of(roomItems.get(0).id(), true), Map.of()))).isEqualTo(403);
            assertThat(historyStatus(hod, todayKyiv(), todayKyiv())).isEqualTo(403);

            // HISTORY opens both the journal and the checklist (archive rule).
            changeRolePermission(admin, "HEAD_OF_DEPARTMENT", "EQUIPMENT_HISTORY", true);
            assertThat(historyStatus(hod, todayKyiv(), todayKyiv())).isEqualTo(200);
            assertThat(catalogStatus(hod)).isEqualTo(200);
        } finally {
            changeRolePermission(admin, "DOCTOR", "EQUIPMENT_CHECK", false);
            changeRolePermission(admin, "HEAD_OF_DEPARTMENT", "EQUIPMENT_MANAGE", false);
            changeRolePermission(admin, "HEAD_OF_DEPARTMENT", "EQUIPMENT_CORRECT", false);
            changeRolePermission(admin, "HEAD_OF_DEPARTMENT", "EQUIPMENT_HISTORY", false);
            coreJdbc.update("DELETE FROM equipment_check WHERE id IN (?,?)", doctorCheck, hodCheck);
        }
    }

    @Test
    void historyUsesKyivCalendarDaysAndKeepsTheCorrectedSnapshot() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        UUID beforeSpring = historyId(1);
        UUID springStart = historyId(2);
        UUID springLateA = historyId(3);
        UUID springLateB = historyId(4);
        UUID afterSpring = historyId(5);
        UUID fallStart = historyId(6);
        UUID fallLate = historyId(7);
        UUID afterFall = historyId(8);
        List<UUID> ids = List.of(beforeSpring, springStart, springLateA, springLateB,
                afterSpring, fallStart, fallLate, afterFall);
        String inspector = "Інспектор журналу";
        String original = "[{\"id\":101,\"name\":\"Початкова назва\",\"ok\":true,\"note\":null}]";
        String corrected = "[{\"id\":101,\"name\":\"Виправлена назва\",\"ok\":false,"
                + "\"note\":\"Історія\"}]";
        try {
            // 29.03.2026 is the Kyiv spring-forward day: it lasts 23 hours.
            insertCheck(beforeSpring, "2026-03-28T21:59:59Z", 1, "813 кабінет", inspector,
                    "weekly", original, null, 0);
            insertCheck(springStart, "2026-03-28T22:00:00Z", 1, "813 кабінет", inspector,
                    "weekly", original, corrected, 2);
            insertCheck(springLateA, "2026-03-29T20:59:59Z", 1, "813 кабінет", inspector,
                    "extra", original, null, 0);
            insertCheck(springLateB, "2026-03-29T20:59:59Z", 1, "813 кабінет", inspector,
                    "extra", original, null, 0);
            insertCheck(afterSpring, "2026-03-29T21:00:00Z", 1, "813 кабінет", inspector,
                    "weekly", original, null, 0);
            // 25.10.2026 is the Kyiv fall-back day: it lasts 25 hours.
            insertCheck(fallStart, "2026-10-24T21:00:00Z", 2, "713 кабінет", inspector,
                    "weekly", original, null, 0);
            insertCheck(fallLate, "2026-10-25T21:59:59Z", 2, "713 кабінет", inspector,
                    "weekly", original, null, 0);
            insertCheck(afterFall, "2026-10-25T22:00:00Z", 2, "713 кабінет", inspector,
                    "weekly", original, null, 0);

            assertThat(historyIds(admin, "2026-03-28", "2026-03-28"))
                    .containsExactly(beforeSpring.toString());
            List<HistoryView> spring = ours(history(admin, "2026-03-29", "2026-03-29"));
            assertThat(spring).extracting(HistoryView::id)
                    .containsExactly(springLateA.toString(), springLateB.toString(),
                            springStart.toString());
            assertThat(spring.get(0).time()).isEqualTo("29.03.2026 23:59");
            assertThat(spring.get(1).time()).isEqualTo("29.03.2026 23:59");
            assertThat(spring.get(2).time()).isEqualTo("29.03.2026 00:00");
            assertThat(spring.get(2).revision()).isEqualTo(2);
            assertThat(spring.get(2).location()).isEqualTo("813 кабінет");
            assertThat(spring.get(2).inspector()).isEqualTo(inspector);
            JsonNode correctedItems = json.readTree(spring.get(2).items());
            assertThat(correctedItems.get(0).get("name").asText()).isEqualTo("Виправлена назва");
            assertThat(spring.get(2).items()).doesNotContain("Початкова назва");

            assertThat(historyIds(admin, "2026-03-30", "2026-03-30"))
                    .containsExactly(afterSpring.toString());
            assertThat(historyIds(admin, "2026-10-25", "2026-10-25"))
                    .containsExactly(fallLate.toString(), fallStart.toString());
            assertThat(historyIds(admin, "2026-10-26", "2026-10-26"))
                    .containsExactly(afterFall.toString());
            assertThat(ours(history(admin, "2026-04-01", "2026-04-02"))).isEmpty();

            // Audit v2: one journal view per opening.
            int before = historyAuditCount();
            history(admin, "2026-03-29", "2026-03-29");
            assertThat(historyAuditCount()).isEqualTo(before + 1);

            assertThat(historyStatus(admin, "2026-03-30", "2026-03-29")).isEqualTo(400);
            assertThat(historyStatus(admin, "2026-03-29", null)).isEqualTo(400);
            assertThat(historyStatus(admin, null, "2026-03-29")).isEqualTo(400);
            assertThat(historyStatus(admin, "2026-13-01", "2026-03-29")).isEqualTo(400);
        } finally {
            for (UUID id : ids) {
                coreJdbc.update("DELETE FROM equipment_check WHERE id=?", id);
            }
        }
    }

    @Test
    void historyKeepsTheRoomAndItemNamesOfTheSnapshotAfterMove() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        List<CatalogView> roomItems = catalog(admin).stream()
                .filter(item -> item.room() == 1).toList();
        int itemId = roomItems.get(0).id();
        String originalName = roomItems.get(0).name();
        String roomName = coreJdbc.queryForObject(
                "SELECT name FROM equipment_room WHERE id=1", String.class);
        UUID checkId = UUID.randomUUID();
        try {
            assertThat(post(admin, submission(checkId, 1, "extra",
                    Map.of(itemId, true), Map.of()))).isEqualTo(204);
            coreJdbc.update("UPDATE equipment_item SET name=? WHERE id=?",
                    "Перейменовано після перевірки", itemId);
            coreJdbc.update("UPDATE equipment_item SET room_id=2 WHERE id=?", itemId);

            String today = todayKyiv();
            List<HistoryView> found = history(admin, today, today).stream()
                    .filter(row -> checkId.toString().equals(row.id())).toList();
            assertThat(found).hasSize(1);
            assertThat(found.get(0).location()).isEqualTo(roomName);
            JsonNode items = json.readTree(found.get(0).items());
            assertThat(items.get(0).get("name").asText()).isEqualTo(originalName);
        } finally {
            coreJdbc.update("UPDATE equipment_item SET room_id=1 WHERE id=?", itemId);
            coreJdbc.update("UPDATE equipment_item SET name=? WHERE id=?", originalName, itemId);
            coreJdbc.update("DELETE FROM equipment_check WHERE id=?", checkId);
        }
    }

    private List<Integer> concurrentPost(String token, Map<String, Object> body) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<Integer> first = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return post(token, body);
            });
            Future<Integer> second = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return post(token, body);
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            return List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private List<CatalogView> catalog(String token) {
        var res = restTemplate.exchange("/api/equipment-checks/catalog", HttpMethod.GET,
                equipmentGet(token), CatalogView[].class);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        return Arrays.asList(res.getBody() == null ? new CatalogView[0] : res.getBody());
    }

    private int catalogStatus(String token) {
        return restTemplate.exchange("/api/equipment-checks/catalog", HttpMethod.GET,
                equipmentGet(token), String.class).getStatusCode().value();
    }

    private List<HistoryView> history(String token, String from, String to) {
        var res = restTemplate.exchange(historyPath(from, to), HttpMethod.GET,
                equipmentGet(token), HistoryView[].class);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        return Arrays.asList(res.getBody() == null ? new HistoryView[0] : res.getBody());
    }

    private int historyStatus(String token, String from, String to) {
        return restTemplate.exchange(historyPath(from, to), HttpMethod.GET,
                equipmentGet(token), String.class).getStatusCode().value();
    }

    private List<String> historyIds(String token, String from, String to) {
        return ours(history(token, from, to)).stream().map(HistoryView::id).toList();
    }

    private List<HistoryView> ours(List<HistoryView> rows) {
        return rows.stream().filter(row -> row.id().startsWith(HISTORY_PREFIX)).toList();
    }

    private String historyPath(String from, String to) {
        List<String> params = new ArrayList<>();
        if (from != null) {
            params.add("from=" + from);
        }
        if (to != null) {
            params.add("to=" + to);
        }
        return "/api/equipment-checks" + (params.isEmpty() ? "" : "?" + String.join("&", params));
    }

    private void insertCheck(UUID id, String instant, int room, String location, String inspector,
                             String kind, String items, String correctedItems, int revision) {
        coreJdbc.update("""
                INSERT INTO equipment_check (id, created_at, user_id, full_name, room_id,
                    room_name, kind, items, corrected_items, revision)
                VALUES (?, ?::timestamptz, (SELECT id FROM users ORDER BY id LIMIT 1), ?, ?, ?,
                    ?, ?::jsonb, ?::jsonb, ?)
                """, id, instant, inspector, room, location, kind, items, correctedItems, revision);
    }

    private int historyAuditCount() {
        Integer value = coreJdbc.queryForObject("""
                SELECT COUNT(*) FROM audit_events
                WHERE action='platform.equipment.check.history.view'
                """, Integer.class);
        return value == null ? 0 : value;
    }

    private String todayKyiv() {
        return LocalDate.now(ZoneId.of("Europe/Kyiv")).toString();
    }

    private static UUID historyId(int suffix) {
        return UUID.fromString(HISTORY_PREFIX + String.format("%012d", suffix));
    }

    private int post(String token, Map<String, Object> body) {
        return restTemplate.exchange("/api/equipment-checks", HttpMethod.POST,
                equipmentEntity(body, token), String.class).getStatusCode().value();
    }

    private HttpEntity<Void> equipmentGet(String token) {
        return new HttpEntity<>(null, equipmentHeaders(token));
    }

    private HttpEntity<Map<String, Object>> equipmentEntity(Map<String, Object> body, String token) {
        return new HttpEntity<>(body, equipmentHeaders(token));
    }

    private HttpHeaders equipmentHeaders(String token) {
        HttpHeaders headers = authHeaders(token);
        headers.set("X-Equipment-Build-Sha", gate.buildSha());
        return headers;
    }

    private Map<String, Object> submission(UUID id, int room, String kind,
                                           Map<Integer, Boolean> answers,
                                           Map<Integer, String> notes) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", id.toString());
        body.put("room", room);
        body.put("kind", kind);
        body.put("answers", answers);
        body.put("notes", notes);
        return body;
    }

    private Map<Integer, Boolean> allAnswers(List<CatalogView> items) {
        Map<Integer, Boolean> answers = new LinkedHashMap<>();
        items.forEach(item -> answers.put(item.id(), true));
        return answers;
    }

    private int checkCount(UUID id) {
        Integer value = coreJdbc.queryForObject(
                "SELECT COUNT(*) FROM equipment_check WHERE id=?", Integer.class, id);
        return value == null ? 0 : value;
    }

    private JsonNode snapshot(UUID id) {
        String value = coreJdbc.queryForObject(
                "SELECT items::text FROM equipment_check WHERE id=?", String.class, id);
        return json.readTree(value);
    }

    private int auditCount(UUID id) {
        Integer value = coreJdbc.queryForObject("""
                SELECT COUNT(*) FROM audit_events e
                JOIN audit_event_targets t ON t.audit_id = e.audit_id
                WHERE e.action='platform.equipment.check.create'
                  AND t.entity_type='EquipmentCheck' AND t.entity_id=?
                """, Integer.class, id.toString());
        return value == null ? 0 : value;
    }

    private void changeRolePermission(String admin, String role, String code, boolean granted) {
        var res = restTemplate.exchange("/api/admin/permissions", HttpMethod.PUT,
                authEntity(Map.of("role", role, "permissionCode", code, "granted", granted), admin),
                String.class);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}