package com.superhumans.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.superhumans.equipment.EquipmentFeatureGate;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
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
 * #531: room inventory, add/move/return. Covers empty rooms, same-named items,
 * A→B→C with a rejected stale return, C→B return, exact replay, stale source,
 * inactive items, concurrent returns, historical check vs current inventory,
 * audit and a forced-history rollback that must leave no partial move.
 */
class EquipmentInventoryIntegrationTest extends AbstractIntegrationTest {

    private static final int ROOM_A = 997;
    private static final int ROOM_B = 998;
    private static final int ROOM_C = 999;
    private static final int ROOM_EMPTY = 996;

    @Autowired
    @Qualifier("coreJdbcTemplate")
    private JdbcTemplate coreJdbc;

    @Autowired
    private EquipmentFeatureGate gate;

    @Autowired
    private ObjectMapper json;

    public record InventoryView(int room, String location, Integer id, String name) {
    }

    public record MovementView(UUID id, int item, String name, String source, String destination,
                               int sourceId, int destinationId, boolean canReturn, String actor,
                               String reason, String time) {
    }

    @Test
    void inventoryShowsEmptyRoomsAndAddsSameNamedItemsWithDistinctIds() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        resetRooms();
        UUID firstRequest = UUID.randomUUID();
        UUID secondRequest = UUID.randomUUID();
        try {
            List<InventoryView> before = inventory(admin);
            InventoryView empty = before.stream()
                    .filter(row -> row.room() == ROOM_EMPTY).findFirst().orElseThrow();
            assertThat(empty.id()).isNull();
            assertThat(empty.name()).isNull();
            assertThat(empty.location()).isNotBlank();

            assertThat(add(admin, firstRequest, ROOM_EMPTY, "Тестовий апарат", "Додано")).isEqualTo(204);
            assertThat(add(admin, secondRequest, ROOM_EMPTY, "Тестовий апарат", "Додано")).isEqualTo(204);
            List<InventoryView> added = inventory(admin).stream()
                    .filter(row -> row.room() == ROOM_EMPTY).toList();
            assertThat(added).hasSize(2);
            assertThat(added).extracting(InventoryView::name)
                    .containsExactly("Тестовий апарат", "Тестовий апарат");
            assertThat(added.get(0).id()).isPositive();
            assertThat(added.get(1).id()).isPositive();
            assertThat(added.get(0).id()).isNotEqualTo(added.get(1).id());
            int firstItem = added.get(0).id();
            int secondItem = added.get(1).id();
            assertThat(inventoryAuditCount(firstItem)).isEqualTo(1);
            assertThat(inventoryAuditCount(secondItem)).isEqualTo(1);

            // Exact replay: no new item, no new event.
            assertThat(add(admin, firstRequest, ROOM_EMPTY, "Тестовий апарат", "Додано")).isEqualTo(204);
            assertThat(inventory(admin).stream().filter(row -> row.room() == ROOM_EMPTY).count())
                    .isEqualTo(2);
            assertThat(inventoryAuditCount(firstItem)).isEqualTo(1);
            // Different payload with the same UUID is a conflict.
            assertThat(add(admin, firstRequest, ROOM_EMPTY, "Інша назва", "Додано")).isEqualTo(409);

            assertThat(add(admin, UUID.randomUUID(), 123456, "Апарат", "Додано")).isEqualTo(400);
            assertThat(add(admin, UUID.randomUUID(), ROOM_EMPTY, "Апарат", " ")).isEqualTo(400);
            assertThat(add(admin, UUID.randomUUID(), ROOM_EMPTY, "Апарат", "x".repeat(1001)))
                    .isEqualTo(400);
            assertThat(add(admin, UUID.randomUUID(), ROOM_EMPTY, " ", "Додано")).isEqualTo(400);
            assertThat(add(admin, UUID.randomUUID(), ROOM_EMPTY, "x".repeat(251), "Додано"))
                    .isEqualTo(400);
            assertThat(changeStatus(admin, Map.of(
                    "requestId", UUID.randomUUID().toString(), "toRoom", ROOM_EMPTY,
                    "item", firstItem, "name", "Апарат", "reason", "Додано"))).isEqualTo(400);
            Map<String, Object> missingId = new LinkedHashMap<>();
            missingId.put("toRoom", ROOM_EMPTY);
            missingId.put("name", "Апарат");
            missingId.put("reason", "Додано");
            assertThat(changeStatus(admin, missingId)).isEqualTo(400);

            // MANAGE is required for reads and writes.
            String doctor = getDoctorToken();
            changeRolePermission(admin, "DOCTOR", "EQUIPMENT_MANAGE", true);
            try {
                assertThat(inventoryStatus(doctor)).isEqualTo(200);
                assertThat(add(doctor, UUID.randomUUID(), ROOM_EMPTY, "Лікарський", "Додано"))
                        .isEqualTo(204);
            } finally {
                changeRolePermission(admin, "DOCTOR", "EQUIPMENT_MANAGE", false);
            }
            assertThat(inventoryStatus(doctor)).isEqualTo(403);
            assertThat(add(doctor, UUID.randomUUID(), ROOM_EMPTY, "Після відкликання", "Додано"))
                    .isEqualTo(403);
        } finally {
            resetRooms();
        }
    }

    @Test
    void moveReturnChainReplayAndHistoricalCheckAreConsistent() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        resetRooms();
        UUID addRequest = UUID.randomUUID();
        UUID moveOne = UUID.randomUUID();
        UUID moveTwo = UUID.randomUUID();
        UUID returnRequest = UUID.randomUUID();
        UUID checkId = UUID.randomUUID();
        try {
            assertThat(add(admin, addRequest, ROOM_A, "Ланцюговий апарат", "Додано")).isEqualTo(204);
            int item = inventory(admin).stream()
                    .filter(row -> row.room() == ROOM_A).findFirst().orElseThrow().id();
            assertThat(createCheck(admin, checkId, item)).isEqualTo(204);

            assertThat(move(admin, moveOne, item, ROOM_A, ROOM_B, "A → B")).isEqualTo(204);
            assertThat(move(admin, moveTwo, item, ROOM_B, ROOM_C, "B → C")).isEqualTo(204);
            assertThat(roomOf(admin, item)).isEqualTo(ROOM_C);

            List<MovementView> movements = movements(admin).stream()
                    .filter(row -> row.item() == item).toList();
            assertThat(movements).hasSize(2);
            assertThat(movements.get(0).id()).isEqualTo(moveTwo);
            assertThat(movements.get(0).sourceId()).isEqualTo(ROOM_B);
            assertThat(movements.get(0).destinationId()).isEqualTo(ROOM_C);
            assertThat(movements.get(0).canReturn()).isTrue();
            assertThat(movements.get(1).id()).isEqualTo(moveOne);
            assertThat(movements.get(1).canReturn()).isFalse();

            // Returning the first movement while B→C is the latest is stale.
            assertThat(returnItem(admin, UUID.randomUUID(), item, ROOM_B, ROOM_A, moveOne,
                    "Повернення першої події")).isEqualTo(409);
            // A normal move with a stale source is also refused.
            assertThat(move(admin, UUID.randomUUID(), item, ROOM_A, ROOM_B, "Застаріле джерело"))
                    .isEqualTo(409);

            // Return the latest movement C→B.
            assertThat(returnItem(admin, returnRequest, item, ROOM_C, ROOM_B, moveTwo,
                    "Повернення C → B")).isEqualTo(204);
            assertThat(roomOf(admin, item)).isEqualTo(ROOM_B);
            List<MovementView> afterReturn = movements(admin).stream()
                    .filter(row -> row.item() == item).toList();
            assertThat(afterReturn).hasSize(3);
            assertThat(afterReturn.get(0).id()).isEqualTo(returnRequest);
            assertThat(afterReturn.get(0).sourceId()).isEqualTo(ROOM_C);
            assertThat(afterReturn.get(0).destinationId()).isEqualTo(ROOM_B);
            assertThat(afterReturn.get(0).canReturn()).isTrue();
            assertThat(afterReturn.get(1).canReturn()).isFalse();

            // Lost-response replay: no new history row, no new audit.
            int auditBefore = inventoryAuditCount(item);
            assertThat(returnItem(admin, returnRequest, item, ROOM_C, ROOM_B, moveTwo,
                    "Повернення C → B")).isEqualTo(204);
            assertThat(movements(admin).stream().filter(row -> row.item() == item).count())
                    .isEqualTo(3);
            assertThat(inventoryAuditCount(item)).isEqualTo(auditBefore);
            // A different reason with the same UUID is a conflict.
            assertThat(returnItem(admin, returnRequest, item, ROOM_C, ROOM_B, moveTwo,
                    "Інша причина")).isEqualTo(409);
            // The already used movement cannot be returned again.
            assertThat(returnItem(admin, UUID.randomUUID(), item, ROOM_B, ROOM_A, moveOne,
                    "Повторне посилання")).isEqualTo(409);

            // An inactive item cannot be moved or returned.
            coreJdbc.update("UPDATE equipment_item SET active=FALSE WHERE id=?", item);
            try {
                assertThat(move(admin, UUID.randomUUID(), item, ROOM_B, ROOM_C, "Неактивне"))
                        .isEqualTo(409);
            } finally {
                coreJdbc.update("UPDATE equipment_item SET active=TRUE WHERE id=?", item);
            }

            // The historical check keeps the room from its creation; inventory shows B.
            List<Map<String, Object>> journal = journal(admin);
            Map<String, Object> check = journal.stream()
                    .filter(row -> checkId.toString().equals(row.get("id"))).findFirst()
                    .orElseThrow();
            assertThat(check.get("location")).isEqualTo("Тестова кімната A");
            JsonNode checkItems = json.readTree((String) check.get("items"));
            assertThat(checkItems.get(0).get("name").asText()).isEqualTo("Ланцюговий апарат");
            assertThat(roomOf(admin, item)).isEqualTo(ROOM_B);
            assertThat(inventoryAuditCount(item)).isEqualTo(4);

            // Missing target and a non-reversed return are invalid input.
            assertThat(move(admin, UUID.randomUUID(), item, ROOM_B, 123456, "Немає цілі"))
                    .isEqualTo(400);
            assertThat(returnItem(admin, UUID.randomUUID(), item, ROOM_B, ROOM_A, moveTwo,
                    "Неправильний напрямок")).isEqualTo(409);
            // A move must not carry a name; a return needs reversalOf.
            Map<String, Object> namedMove = new LinkedHashMap<>();
            namedMove.put("requestId", UUID.randomUUID().toString());
            namedMove.put("item", item);
            namedMove.put("fromRoom", ROOM_B);
            namedMove.put("toRoom", ROOM_C);
            namedMove.put("name", "Зайва назва");
            namedMove.put("reason", "Переміщення");
            assertThat(changeStatus(admin, namedMove)).isEqualTo(400);
            // Without reversalOf the same fields describe a normal move, not a return.
            assertThat(move(admin, UUID.randomUUID(), item, ROOM_B, ROOM_A, "Звичайне переміщення"))
                    .isEqualTo(204);
        } finally {
            coreJdbc.update("DELETE FROM equipment_check WHERE id=?", checkId);
            resetRooms();
        }
    }

    @Test
    void concurrentDifferentReturnsToOneMovementLeaveOneChangeAndOneConflict() throws Exception {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        resetRooms();
        try {
            assertThat(add(admin, UUID.randomUUID(), ROOM_A, "Конкурентний апарат", "Додано"))
                    .isEqualTo(204);
            int item = inventory(admin).stream()
                    .filter(row -> row.room() == ROOM_A).findFirst().orElseThrow().id();
            UUID move = UUID.randomUUID();
            assertThat(move(admin, move, item, ROOM_A, ROOM_B, "A → B")).isEqualTo(204);

            Map<String, Object> left = returnBody(UUID.randomUUID(), item, ROOM_B, ROOM_A, move,
                    "Перше повернення");
            Map<String, Object> right = returnBody(UUID.randomUUID(), item, ROOM_B, ROOM_A, move,
                    "Друге повернення");
            List<Integer> statuses = concurrentReturns(admin, left, right);
            assertThat(statuses).containsExactlyInAnyOrder(204, 409);
            assertThat(movements(admin).stream().filter(row -> row.item() == item).count())
                    .isEqualTo(2);
            assertThat(roomOf(admin, item)).isEqualTo(ROOM_A);
            assertThat(inventoryAuditCount(item)).isEqualTo(3);
        } finally {
            resetRooms();
        }
    }

    @Test
    void forcedHistoryFailureRollsBackTheMove() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        resetRooms();
        UUID moveRequest = UUID.randomUUID();
        try {
            assertThat(add(admin, UUID.randomUUID(), ROOM_A, "Відкатний апарат", "Додано"))
                    .isEqualTo(204);
            int item = inventory(admin).stream()
                    .filter(row -> row.room() == ROOM_A).findFirst().orElseThrow().id();
            coreJdbc.execute(
                    "DROP TRIGGER IF EXISTS eq531_fail_history ON equipment_inventory_change");
            coreJdbc.execute("DROP FUNCTION IF EXISTS eq531_fail_history()");
            coreJdbc.execute("""
                    CREATE OR REPLACE FUNCTION eq531_fail_history() RETURNS trigger AS $$
                    BEGIN RAISE EXCEPTION 'forced inventory rollback'; END;
                    $$ LANGUAGE plpgsql
                    """);
            coreJdbc.execute("""
                    CREATE TRIGGER eq531_fail_history BEFORE INSERT ON equipment_inventory_change
                    FOR EACH ROW WHEN (NEW.request_id = '%s'::uuid)
                    EXECUTE FUNCTION eq531_fail_history()
                    """.formatted(moveRequest));
            try {
                assertThat(move(admin, moveRequest, item, ROOM_A, ROOM_B, "Примусовий відкат"))
                        .isEqualTo(500);
            } finally {
                coreJdbc.execute(
                        "DROP TRIGGER IF EXISTS eq531_fail_history ON equipment_inventory_change");
                coreJdbc.execute("DROP FUNCTION IF EXISTS eq531_fail_history()");
            }
            assertThat(roomOf(admin, item)).isEqualTo(ROOM_A);
            assertThat(movementCount(item, moveRequest)).isZero();
            assertThat(inventoryAuditCount(item)).isEqualTo(1);
        } finally {
            resetRooms();
        }
    }

    private void resetRooms() {
        List<Integer> rooms = List.of(ROOM_EMPTY, ROOM_A, ROOM_B, ROOM_C);
        coreJdbc.update("""
                DELETE FROM equipment_inventory_change
                WHERE from_room IN (?,?,?,?) OR to_room IN (?,?,?,?)
                """, ROOM_EMPTY, ROOM_A, ROOM_B, ROOM_C,
                ROOM_EMPTY, ROOM_A, ROOM_B, ROOM_C);
        coreJdbc.update("""
                DELETE FROM equipment_check_correction
                WHERE check_id IN (SELECT id FROM equipment_check WHERE room_id IN (?,?,?,?))
                """, ROOM_EMPTY, ROOM_A, ROOM_B, ROOM_C);
        coreJdbc.update("DELETE FROM equipment_item WHERE room_id IN (?,?,?,?)",
                ROOM_EMPTY, ROOM_A, ROOM_B, ROOM_C);
        coreJdbc.update("DELETE FROM equipment_check WHERE room_id IN (?,?,?,?)",
                ROOM_EMPTY, ROOM_A, ROOM_B, ROOM_C);
        coreJdbc.update("DELETE FROM equipment_room WHERE id IN (?,?,?,?)",
                ROOM_EMPTY, ROOM_A, ROOM_B, ROOM_C);
        coreJdbc.update("""
                INSERT INTO equipment_room(id,name) VALUES
                    (?, 'Тестова кімната 996'),
                    (?, 'Тестова кімната A'),
                    (?, 'Тестова кімната B'),
                    (?, 'Тестова кімната C')
                """, ROOM_EMPTY, ROOM_A, ROOM_B, ROOM_C);
    }

    private int createCheck(String token, UUID checkId, int item) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", checkId.toString());
        body.put("room", ROOM_A);
        body.put("kind", "weekly");
        body.put("answers", Map.of(item, true));
        body.put("notes", Map.of());
        return restTemplate.exchange("/api/equipment-checks", HttpMethod.POST,
                equipmentEntity(body, token), String.class).getStatusCode().value();
    }

    private List<InventoryView> inventory(String token) {
        var response = restTemplate.exchange("/api/equipment-checks/inventory", HttpMethod.GET,
                equipmentGet(token), InventoryView[].class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return Arrays.asList(response.getBody() == null ? new InventoryView[0] : response.getBody());
    }

    private int inventoryStatus(String token) {
        return restTemplate.exchange("/api/equipment-checks/inventory", HttpMethod.GET,
                equipmentGet(token), String.class).getStatusCode().value();
    }

    private List<MovementView> movements(String token) {
        var response = restTemplate.exchange("/api/equipment-checks/inventory/movements",
                HttpMethod.GET, equipmentGet(token), MovementView[].class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return Arrays.asList(response.getBody() == null ? new MovementView[0] : response.getBody());
    }

    private int add(String token, UUID requestId, int toRoom, String name, String reason) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requestId", requestId.toString());
        body.put("toRoom", toRoom);
        body.put("name", name);
        body.put("reason", reason);
        return changeStatus(token, body);
    }

    private int move(String token, UUID requestId, int item, int fromRoom, int toRoom,
                     String reason) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requestId", requestId.toString());
        body.put("item", item);
        body.put("fromRoom", fromRoom);
        body.put("toRoom", toRoom);
        body.put("reason", reason);
        return changeStatus(token, body);
    }

    private int returnItem(String token, UUID requestId, int item, int fromRoom, int toRoom,
                           UUID reversalOf, String reason) {
        return changeStatus(token, returnBody(requestId, item, fromRoom, toRoom, reversalOf, reason));
    }

    private Map<String, Object> returnBody(UUID requestId, int item, int fromRoom, int toRoom,
                                           UUID reversalOf, String reason) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requestId", requestId.toString());
        body.put("item", item);
        body.put("fromRoom", fromRoom);
        body.put("toRoom", toRoom);
        body.put("reversalOf", reversalOf.toString());
        body.put("reason", reason);
        return body;
    }

    private int changeStatus(String token, Map<String, Object> body) {
        return restTemplate.exchange("/api/equipment-checks/inventory", HttpMethod.POST,
                equipmentEntity(body, token), String.class).getStatusCode().value();
    }

    private int roomOf(String token, int item) {
        return inventory(token).stream().filter(row -> row.id() != null && row.id() == item)
                .findFirst().orElseThrow().room();
    }

    private int inventoryAuditCount(int itemId) {
        Integer value = coreJdbc.queryForObject("""
                SELECT COUNT(*) FROM audit_events e
                JOIN audit_event_targets t ON t.audit_id = e.audit_id
                WHERE e.action='platform.equipment.inventory.change'
                  AND t.entity_type='EquipmentItem' AND t.entity_id=?
                """, Integer.class, Integer.toString(itemId));
        return value == null ? 0 : value;
    }

    private int movementCount(int item, UUID requestId) {
        Integer value = coreJdbc.queryForObject(
                "SELECT COUNT(*) FROM equipment_inventory_change WHERE item_id=? AND request_id=?",
                Integer.class, item, requestId);
        return value == null ? 0 : value;
    }

    private List<Map<String, Object>> journal(String token) {
        String today = LocalDate.now(ZoneId.of("Europe/Kyiv")).toString();
        var response = restTemplate.exchange("/api/equipment-checks?from=" + today + "&to=" + today,
                HttpMethod.GET, equipmentGet(token), List.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody() == null ? List.of() : response.getBody();
    }

    private List<Integer> concurrentReturns(String token, Map<String, Object> left,
                                            Map<String, Object> right) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<Integer> first = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return changeStatus(token, left);
            });
            Future<Integer> second = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return changeStatus(token, right);
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            return List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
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

    private void changeRolePermission(String admin, String role, String code, boolean granted) {
        var response = restTemplate.exchange("/api/admin/permissions", HttpMethod.PUT,
                authEntity(Map.of("role", role, "permissionCode", code, "granted", granted),
                        admin), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}