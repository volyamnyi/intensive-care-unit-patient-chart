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
 * #532: retirement and replacement. Covers retirement without replacement,
 * same-name replacement with a separate ID/history, exact replay, concurrent
 * replacement/move/retirement races, bad input, permissions, historical checks,
 * audit and a forced replacement failure that must roll everything back.
 */
class EquipmentRetirementIntegrationTest extends AbstractIntegrationTest {

    private static final int ROOM_SOURCE = 995;
    private static final int ROOM_OTHER = 994;
    private static final int ROOM_EMPTY = 993;

    @Autowired
    @Qualifier("coreJdbcTemplate")
    private JdbcTemplate coreJdbc;

    @Autowired
    private EquipmentFeatureGate gate;

    @Autowired
    private ObjectMapper json;

    public record InventoryView(int room, String location, Integer id, String name) {
    }

    public record CatalogView(int room, String location, int id, String name) {
    }

    public record RetirementView(UUID id, int item, String name, String source,
                                 Integer replacementId, String replacementName, String actor,
                                 String reason, String time) {
    }

    @Test
    void retireWithoutReplacementReplayValidationAndEmptyRoomReuse() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        resetRooms();
        UUID request = UUID.randomUUID();
        UUID checkId = UUID.randomUUID();
        try {
            assertThat(add(admin, UUID.randomUUID(), ROOM_SOURCE, "Старий апарат", "Додано"))
                    .isEqualTo(204);
            int item = onlyItem(admin, ROOM_SOURCE);
            assertThat(createCheck(admin, checkId, item)).isEqualTo(204);

            // Permissions: MANAGE (or ADMIN) is required.
            String doctor = getDoctorToken();
            assertThat(retirementsStatus(doctor)).isEqualTo(403);
            assertThat(retireStatus(doctor, UUID.randomUUID(), item, ROOM_SOURCE, "Списано",
                    null)).isEqualTo(403);
            changeRolePermission(admin, "DOCTOR", "EQUIPMENT_MANAGE", true);
            try {
                assertThat(retirementsStatus(doctor)).isEqualTo(200);
            } finally {
                changeRolePermission(admin, "DOCTOR", "EQUIPMENT_MANAGE", false);
            }

            assertThat(retireStatus(admin, request, item, ROOM_SOURCE, "  Списано  ", null))
                    .isEqualTo(204);
            assertThat(itemActive(item)).isFalse();
            assertThat(inventory(admin).stream()
                    .filter(row -> row.room() == ROOM_SOURCE && row.id() != null)).isEmpty();
            List<RetirementView> history = retirements(admin);
            assertThat(history).hasSize(1);
            assertThat(history.get(0).item()).isEqualTo(item);
            assertThat(history.get(0).name()).isEqualTo("Старий апарат");
            assertThat(history.get(0).source()).isEqualTo("Тестова кімната 995");
            assertThat(history.get(0).replacementId()).isNull();
            assertThat(history.get(0).replacementName()).isNull();
            assertThat(history.get(0).reason()).isEqualTo("Списано");
            assertThat(history.get(0).time()).matches("\\d{2}\\.\\d{2}\\.\\d{4} \\d{2}:\\d{2}");
            assertThat(retirementAuditCount(item)).isEqualTo(1);

            // Exact replay: no second fact, no second item.
            assertThat(retireStatus(admin, request, item, ROOM_SOURCE, "Списано", null))
                    .isEqualTo(204);
            assertThat(retirements(admin)).hasSize(1);
            assertThat(retirementAuditCount(item)).isEqualTo(1);
            assertThat(inventory(admin).stream()
                    .filter(row -> row.room() == ROOM_SOURCE && row.id() != null)).isEmpty();
            // Different payload with the same UUID.
            assertThat(retireStatus(admin, request, item, ROOM_SOURCE, "Інша причина", null))
                    .isEqualTo(409);
            // A new UUID for the already inactive item.
            assertThat(retireStatus(admin, UUID.randomUUID(), item, ROOM_SOURCE, "Ще раз", null))
                    .isEqualTo(409);

            // The historical checklist keeps its room/name; the old item is not rewritten.
            Map<String, Object> check = journal(admin).stream()
                    .filter(row -> checkId.toString().equals(row.get("id"))).findFirst()
                    .orElseThrow();
            assertThat(check.get("location")).isEqualTo("Тестова кімната 995");
            JsonNode items = json.readTree((String) check.get("items"));
            assertThat(items.get(0).get("name").asText()).isEqualTo("Старий апарат");

            // The empty room can be populated again; the old retirement stays tied to the old ID.
            assertThat(add(admin, UUID.randomUUID(), ROOM_SOURCE, "Старий апарат", "Новий"))
                    .isEqualTo(204);
            int replacementOfEmptyRoom = onlyItem(admin, ROOM_SOURCE);
            assertThat(replacementOfEmptyRoom).isNotEqualTo(item);
            assertThat(retirements(admin)).hasSize(1);

            // Input and room-state validation.
            assertThat(retireStatus(admin, UUID.randomUUID(), item, ROOM_OTHER, "Причина", null))
                    .isEqualTo(409);
            assertThat(retireStatus(admin, UUID.randomUUID(), 999999, ROOM_SOURCE, "Причина", null))
                    .isEqualTo(409);
            Map<String, Object> missing = new LinkedHashMap<>();
            missing.put("item", replacementOfEmptyRoom);
            missing.put("room", ROOM_SOURCE);
            missing.put("reason", "Причина");
            assertThat(retirementStatus(admin, missing)).isEqualTo(400);
            assertThat(retireStatus(admin, UUID.randomUUID(), replacementOfEmptyRoom, ROOM_SOURCE,
                    " ", null)).isEqualTo(400);
            assertThat(retireStatus(admin, UUID.randomUUID(), replacementOfEmptyRoom, ROOM_SOURCE,
                    "x".repeat(1001), null)).isEqualTo(400);
            assertThat(retireStatus(admin, UUID.randomUUID(), replacementOfEmptyRoom, ROOM_SOURCE,
                    "Причина", " ")).isEqualTo(400);
            assertThat(retireStatus(admin, UUID.randomUUID(), replacementOfEmptyRoom, ROOM_SOURCE,
                    "Причина", "x".repeat(251))).isEqualTo(400);
        } finally {
            coreJdbc.update("DELETE FROM equipment_check WHERE id=?", checkId);
            resetRooms();
        }
    }

    @Test
    void replacementCreatesOneNewItemWithSeparateHistory() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        resetRooms();
        UUID request = UUID.randomUUID();
        UUID checkId = UUID.randomUUID();
        try {
            assertThat(add(admin, UUID.randomUUID(), ROOM_SOURCE, "Апарат", "Додано")).isEqualTo(204);
            int oldItem = onlyItem(admin, ROOM_SOURCE);
            assertThat(createCheck(admin, checkId, oldItem)).isEqualTo(204);

            assertThat(retireStatus(admin, request, oldItem, ROOM_SOURCE, "Замінено",
                    "  Апарат  ")).isEqualTo(204);
            assertThat(itemActive(oldItem)).isFalse();
            List<InventoryView> inventory = inventory(admin).stream()
                    .filter(row -> row.room() == ROOM_SOURCE).toList();
            assertThat(inventory).hasSize(1);
            int newItem = inventory.get(0).id();
            assertThat(newItem).isNotEqualTo(oldItem);
            assertThat(inventory.get(0).name()).isEqualTo("Апарат");
            assertThat(itemRoom(newItem)).isEqualTo(ROOM_SOURCE);
            assertThat(itemActive(newItem)).isTrue();

            List<RetirementView> history = retirements(admin);
            assertThat(history).hasSize(1);
            assertThat(history.get(0).item()).isEqualTo(oldItem);
            assertThat(history.get(0).replacementId()).isEqualTo(newItem);
            assertThat(history.get(0).replacementName()).isEqualTo("Апарат");
            assertThat(retirementAuditCount(oldItem)).isEqualTo(1);

            // The catalogue drops the retired item and offers the replacement.
            List<CatalogView> catalog = catalog(admin);
            assertThat(catalog).noneMatch(row -> row.id() == oldItem);
            assertThat(catalog).anyMatch(row -> row.id() == newItem);
            // The checklist created for the old item is still there.
            assertThat(journal(admin).stream().anyMatch(row -> checkId.toString().equals(row.get("id"))))
                    .isTrue();
            // The replacement has no inherited checks or movement history.
            assertThat(coreJdbc.queryForObject("""
                    SELECT COUNT(*) FROM equipment_check
                    WHERE items @> jsonb_build_array(jsonb_build_object('id', ?))
                    """, Integer.class, newItem)).isZero();
            assertThat(coreJdbc.queryForObject(
                    "SELECT COUNT(*) FROM equipment_inventory_change WHERE item_id=?",
                    Integer.class, newItem)).isZero();

            // Exact replay creates no second replacement.
            assertThat(retireStatus(admin, request, oldItem, ROOM_SOURCE, "Замінено", "Апарат"))
                    .isEqualTo(204);
            assertThat(inventory(admin).stream()
                    .filter(row -> row.room() == ROOM_SOURCE && row.id() != null)).hasSize(1);
            assertThat(retirements(admin)).hasSize(1);
            assertThat(retirementAuditCount(oldItem)).isEqualTo(1);
            // A different replacement name with the same UUID is a conflict.
            assertThat(retireStatus(admin, request, oldItem, ROOM_SOURCE, "Замінено", "Інший"))
                    .isEqualTo(409);
        } finally {
            coreJdbc.update("DELETE FROM equipment_check WHERE id=?", checkId);
            resetRooms();
        }
    }

    @Test
    void concurrentReplacementsAndMoveRetireKeepOneConsistentOutcome() throws Exception {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        resetRooms();
        try {
            assertThat(add(admin, UUID.randomUUID(), ROOM_SOURCE, "Паралельний", "Додано"))
                    .isEqualTo(204);
            int item = onlyItem(admin, ROOM_SOURCE);
            Map<String, Object> left = retirementBody(UUID.randomUUID(), item, ROOM_SOURCE,
                    "Заміна 1", "Паралельна заміна");
            Map<String, Object> right = retirementBody(UUID.randomUUID(), item, ROOM_SOURCE,
                    "Паралельна заміна", "Паралельна заміна");
            List<Integer> statuses = concurrentRetirements(admin, left, right);
            assertThat(statuses).containsExactlyInAnyOrder(204, 409);
            assertThat(retirements(admin)).hasSize(1);
            assertThat(inventory(admin).stream()
                    .filter(row -> row.room() == ROOM_SOURCE && row.id() != null)).hasSize(1);
            assertThat(itemActive(item)).isFalse();
            assertThat(retirementAuditCount(item)).isEqualTo(1);
        } finally {
            resetRooms();
        }

        try {
            assertThat(add(admin, UUID.randomUUID(), ROOM_SOURCE, "Рух-виведення", "Додано"))
                    .isEqualTo(204);
            int item = onlyItem(admin, ROOM_SOURCE);
            UUID moveRequest = UUID.randomUUID();
            UUID retireRequest = UUID.randomUUID();
            List<Integer> statuses = concurrentMoveAndRetire(admin, item, moveRequest, retireRequest);
            assertThat(statuses).containsExactlyInAnyOrder(204, 409);
            int retired = retirementCount(item);
            if (retired == 1) {
                assertThat(itemActive(item)).isFalse();
                assertThat(itemRoom(item)).isEqualTo(ROOM_SOURCE);
                assertThat(inventory(admin).stream()
                        .filter(row -> row.room() == ROOM_OTHER && row.id() != null)).isEmpty();
            } else {
                assertThat(itemActive(item)).isTrue();
                assertThat(itemRoom(item)).isEqualTo(ROOM_OTHER);
                assertThat(retirementAuditCount(item)).isZero();
            }
        } finally {
            resetRooms();
        }
    }

    @Test
    void forcedReplacementFailureRollsBackDeactivationAndReplacement() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        resetRooms();
        try {
            assertThat(add(admin, UUID.randomUUID(), ROOM_SOURCE, "Відкат", "Додано")).isEqualTo(204);
            int item = onlyItem(admin, ROOM_SOURCE);
            coreJdbc.execute(
                    "DROP TRIGGER IF EXISTS eq532_fail_replacement ON equipment_item");
            coreJdbc.execute("DROP FUNCTION IF EXISTS eq532_fail_replacement()");
            coreJdbc.execute("""
                    CREATE OR REPLACE FUNCTION eq532_fail_replacement() RETURNS trigger AS $$
                    BEGIN RAISE EXCEPTION 'forced replacement rollback'; END;
                    $$ LANGUAGE plpgsql
                    """);
            coreJdbc.execute("""
                    CREATE TRIGGER eq532_fail_replacement BEFORE INSERT ON equipment_item
                    FOR EACH ROW WHEN (NEW.room_id = %d AND NEW.name = 'Заміна-відкат')
                    EXECUTE FUNCTION eq532_fail_replacement()
                    """.formatted(ROOM_SOURCE));
            try {
                assertThat(retireStatus(admin, UUID.randomUUID(), item, ROOM_SOURCE,
                        "Примусовий відкат", "Заміна-відкат")).isEqualTo(500);
            } finally {
                coreJdbc.execute(
                        "DROP TRIGGER IF EXISTS eq532_fail_replacement ON equipment_item");
                coreJdbc.execute("DROP FUNCTION IF EXISTS eq532_fail_replacement()");
            }
            assertThat(itemActive(item)).isTrue();
            assertThat(retirementCount(item)).isZero();
            assertThat(retirementAuditCount(item)).isZero();
            assertThat(inventory(admin).stream()
                    .filter(row -> row.room() == ROOM_SOURCE && row.id() == item)).hasSize(1);
            assertThat(coreJdbc.queryForObject("""
                    SELECT COUNT(*) FROM equipment_item
                    WHERE room_id=? AND name='Заміна-відкат'
                    """, Integer.class, ROOM_SOURCE)).isZero();
        } finally {
            resetRooms();
        }
    }

    private void resetRooms() {
        List<Integer> rooms = List.of(ROOM_SOURCE, ROOM_OTHER, ROOM_EMPTY);
        coreJdbc.update("DELETE FROM equipment_retirement WHERE room_id IN (?,?,?)",
                ROOM_SOURCE, ROOM_OTHER, ROOM_EMPTY);
        coreJdbc.update("DELETE FROM equipment_inventory_change WHERE from_room IN (?,?,?) "
                        + "OR to_room IN (?,?,?)", ROOM_SOURCE, ROOM_OTHER, ROOM_EMPTY,
                ROOM_SOURCE, ROOM_OTHER, ROOM_EMPTY);
        coreJdbc.update("""
                DELETE FROM equipment_check_correction
                WHERE check_id IN (SELECT id FROM equipment_check WHERE room_id IN (?,?,?))
                """, ROOM_SOURCE, ROOM_OTHER, ROOM_EMPTY);
        coreJdbc.update("DELETE FROM equipment_check WHERE room_id IN (?,?,?)",
                ROOM_SOURCE, ROOM_OTHER, ROOM_EMPTY);
        coreJdbc.update("DELETE FROM equipment_item WHERE room_id IN (?,?,?)",
                ROOM_SOURCE, ROOM_OTHER, ROOM_EMPTY);
        coreJdbc.update("DELETE FROM equipment_room WHERE id IN (?,?,?)",
                ROOM_SOURCE, ROOM_OTHER, ROOM_EMPTY);
        coreJdbc.update("""
                INSERT INTO equipment_room(id,name) VALUES
                    (?, 'Тестова кімната 995'),
                    (?, 'Тестова кімната 994'),
                    (?, 'Тестова кімната 993')
                """, ROOM_SOURCE, ROOM_OTHER, ROOM_EMPTY);
    }

    private int add(String token, UUID requestId, int room, String name, String reason) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requestId", requestId.toString());
        body.put("toRoom", room);
        body.put("name", name);
        body.put("reason", reason);
        return changeStatus(token, body);
    }

    private int moveStatus(String token, UUID requestId, int item, int fromRoom, int toRoom,
                           String reason) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requestId", requestId.toString());
        body.put("item", item);
        body.put("fromRoom", fromRoom);
        body.put("toRoom", toRoom);
        body.put("reason", reason);
        return changeStatus(token, body);
    }

    private int changeStatus(String token, Map<String, Object> body) {
        return restTemplate.exchange("/api/equipment-checks/inventory", HttpMethod.POST,
                equipmentEntity(body, token), String.class).getStatusCode().value();
    }

    private Map<String, Object> retirementBody(UUID requestId, int item, int room, String reason,
                                               String replacementName) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requestId", requestId.toString());
        body.put("item", item);
        body.put("room", room);
        body.put("reason", reason);
        body.put("replacementName", replacementName);
        return body;
    }

    private int retireStatus(String token, UUID requestId, int item, int room, String reason,
                             String replacementName) {
        return retirementStatus(token, retirementBody(requestId, item, room, reason,
                replacementName));
    }

    private int retirementStatus(String token, Map<String, Object> body) {
        return restTemplate.exchange("/api/equipment-checks/inventory/retirements",
                HttpMethod.POST, equipmentEntity(body, token), String.class)
                .getStatusCode().value();
    }

    private int retirementsStatus(String token) {
        return restTemplate.exchange("/api/equipment-checks/inventory/retirements",
                HttpMethod.GET, equipmentGet(token), String.class).getStatusCode().value();
    }

    private List<RetirementView> retirements(String token) {
        var response = restTemplate.exchange("/api/equipment-checks/inventory/retirements",
                HttpMethod.GET, equipmentGet(token), RetirementView[].class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return Arrays.asList(response.getBody() == null
                ? new RetirementView[0] : response.getBody());
    }

    private List<InventoryView> inventory(String token) {
        var response = restTemplate.exchange("/api/equipment-checks/inventory", HttpMethod.GET,
                equipmentGet(token), InventoryView[].class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return Arrays.asList(response.getBody() == null ? new InventoryView[0] : response.getBody());
    }

    private List<CatalogView> catalog(String token) {
        var response = restTemplate.exchange("/api/equipment-checks/catalog", HttpMethod.GET,
                equipmentGet(token), CatalogView[].class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return Arrays.asList(response.getBody() == null ? new CatalogView[0] : response.getBody());
    }

    private int onlyItem(String token, int room) {
        return inventory(token).stream()
                .filter(row -> row.room() == room && row.id() != null)
                .findFirst().orElseThrow().id();
    }

    private int createCheck(String token, UUID checkId, int item) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", checkId.toString());
        body.put("room", ROOM_SOURCE);
        body.put("kind", "weekly");
        body.put("answers", Map.of(item, true));
        body.put("notes", Map.of());
        return restTemplate.exchange("/api/equipment-checks", HttpMethod.POST,
                equipmentEntity(body, token), String.class).getStatusCode().value();
    }

    private List<Map<String, Object>> journal(String token) {
        String today = LocalDate.now(ZoneId.of("Europe/Kyiv")).toString();
        var response = restTemplate.exchange("/api/equipment-checks?from=" + today + "&to=" + today,
                HttpMethod.GET, equipmentGet(token), List.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody() == null ? List.of() : response.getBody();
    }

    private boolean itemActive(int item) {
        return Boolean.TRUE.equals(coreJdbc.queryForObject(
                "SELECT active FROM equipment_item WHERE id=?", Boolean.class, item));
    }

    private int itemRoom(int item) {
        Integer value = coreJdbc.queryForObject(
                "SELECT room_id FROM equipment_item WHERE id=?", Integer.class, item);
        return value == null ? -1 : value;
    }

    private int retirementCount(int item) {
        Integer value = coreJdbc.queryForObject(
                "SELECT COUNT(*) FROM equipment_retirement WHERE item_id=?", Integer.class, item);
        return value == null ? 0 : value;
    }

    private int retirementAuditCount(int item) {
        Integer value = coreJdbc.queryForObject("""
                SELECT COUNT(*) FROM audit_events e
                JOIN audit_event_targets t ON t.audit_id = e.audit_id
                WHERE e.action='platform.equipment.inventory.retire'
                  AND t.entity_type='EquipmentItem' AND t.entity_id=?
                """, Integer.class, Integer.toString(item));
        return value == null ? 0 : value;
    }

    private List<Integer> concurrentRetirements(String token, Map<String, Object> left,
                                                Map<String, Object> right) throws Exception {
        return concurrent(token, () -> retirementStatus(token, left),
                () -> retirementStatus(token, right));
    }

    private List<Integer> concurrentMoveAndRetire(String token, int item, UUID moveRequest,
                                                  UUID retireRequest) throws Exception {
        return concurrent(token, () -> moveStatus(token, moveRequest, item, ROOM_SOURCE,
                        ROOM_OTHER, "Конкурентне переміщення"),
                () -> retireStatus(token, retireRequest, item, ROOM_SOURCE,
                        "Конкурентне виведення", null));
    }

    private List<Integer> concurrent(String token, java.util.concurrent.Callable<Integer> left,
                                     java.util.concurrent.Callable<Integer> right) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<Integer> first = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return left.call();
            });
            Future<Integer> second = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return right.call();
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