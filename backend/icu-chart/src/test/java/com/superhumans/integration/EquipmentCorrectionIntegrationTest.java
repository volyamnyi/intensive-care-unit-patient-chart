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
 * #530: append-only corrections. Covers accumulating revisions, replay,
 * concurrent conflicts, validation, permission separation, audit and the
 * forced-update rollback that must leave no partial history row.
 */
class EquipmentCorrectionIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    @Qualifier("coreJdbcTemplate")
    private JdbcTemplate coreJdbc;

    @Autowired
    private EquipmentFeatureGate gate;

    @Autowired
    private ObjectMapper json;

    public record CatalogView(int room, String location, int id, String name) {
    }

    public record CorrectionView(int revision, String name, int item, boolean wasOk, String wasNote,
                                 boolean ok, String note, String reason, String actor, String time) {
    }

    @Test
    void correctionsAccumulateReplayAndKeepTheOriginalSnapshot() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        List<CatalogView> roomItems = catalog(admin).stream()
                .filter(item -> item.room() == 1).toList();
        int first = roomItems.get(0).id();
        int second = roomItems.get(1).id();
        UUID checkId = UUID.randomUUID();
        UUID firstRequest = UUID.randomUUID();
        UUID secondRequest = UUID.randomUUID();
        String actor = coreJdbc.queryForObject(
                "SELECT full_name FROM users WHERE login='admin'", String.class);
        try {
            assertThat(createCheck(admin, checkId, roomItems)).isEqualTo(204);
            Map<String, Object> firstCorrection = correction(firstRequest, 0, first, false,
                    "Не тримає", "Перевірка після ремонту");
            assertThat(correctionStatus(admin, checkId, firstCorrection)).isEqualTo(204);
            assertThat(revision(checkId)).isEqualTo(1);
            List<CorrectionView> history = history(admin, checkId);
            assertThat(history).hasSize(1);
            assertThat(history.get(0).revision()).isEqualTo(1);
            assertThat(history.get(0).item()).isEqualTo(first);
            assertThat(history.get(0).wasOk()).isTrue();
            assertThat(history.get(0).wasNote()).isNull();
            assertThat(history.get(0).ok()).isFalse();
            assertThat(history.get(0).note()).isEqualTo("Не тримає");
            assertThat(history.get(0).reason()).isEqualTo("Перевірка після ремонту");
            assertThat(history.get(0).actor()).isEqualTo(actor);
            assertThat(history.get(0).time()).matches("\\d{2}\\.\\d{2}\\.\\d{4} \\d{2}:\\d{2}");
            assertThat(history.get(0).name()).isEqualTo(roomItems.get(0).name());

            Map<String, Object> secondCorrection = correction(secondRequest, 1, second, false,
                    "  Інший опис  ", "  Друга корекція  ");
            assertThat(correctionStatus(admin, checkId, secondCorrection)).isEqualTo(204);
            assertThat(revision(checkId)).isEqualTo(2);
            List<CorrectionView> accumulated = history(admin, checkId);
            assertThat(accumulated).extracting(CorrectionView::revision)
                    .containsExactly(2, 1);
            assertThat(accumulated.get(0).item()).isEqualTo(second);
            assertThat(accumulated.get(0).note()).isEqualTo("Інший опис");
            assertThat(accumulated.get(0).reason()).isEqualTo("Друга корекція");
            assertThat(accumulated.get(0).wasOk()).isTrue();
            assertThat(accumulated.get(1).item()).isEqualTo(first);

            JsonNode original = snapshot(checkId, "items");
            JsonNode corrected = snapshot(checkId, "corrected_items");
            assertThat(original).hasSize(roomItems.size());
            assertThat(corrected).hasSize(roomItems.size());
            assertThat(item(original, first).get("ok").asBoolean()).isTrue();
            assertThat(item(original, first).get("note").isNull()).isTrue();
            assertThat(item(corrected, first).get("ok").asBoolean()).isFalse();
            assertThat(item(corrected, first).get("note").asText()).isEqualTo("Не тримає");
            assertThat(item(corrected, second).get("ok").asBoolean()).isFalse();
            assertThat(item(corrected, second).get("note").asText()).isEqualTo("Інший опис");
            assertThat(auditCount(checkId)).isEqualTo(2);

            // Exact replay after the second correction: no row, no event.
            assertThat(correctionStatus(admin, checkId, firstCorrection)).isEqualTo(204);
            assertThat(history(admin, checkId)).hasSize(2);
            assertThat(revision(checkId)).isEqualTo(2);
            assertThat(auditCount(checkId)).isEqualTo(2);

            // The same request UUID with another payload is a conflict.
            Map<String, Object> changedReplay = correction(firstRequest, 0, first, true,
                    "", "Перевірка після ремонту");
            assertThat(correctionStatus(admin, checkId, changedReplay)).isEqualTo(409);
            assertThat(history(admin, checkId)).hasSize(2);

            // A fresh request based on a stale revision is a conflict.
            assertThat(correctionStatus(admin, checkId,
                    correction(UUID.randomUUID(), 0, first, true, "", "Стара ревізія")))
                    .isEqualTo(409);
            // The effective values are unchanged.
            assertThat(correctionStatus(admin, checkId,
                    correction(UUID.randomUUID(), 2, first, false, "Не тримає", "Ще раз")))
                    .isEqualTo(400);
            // A foreign item, a note on an OK item, blank/oversized reasons and notes.
            assertThat(correctionStatus(admin, checkId,
                    correction(UUID.randomUUID(), 2, 999999, false, "", "Чужа позиція")))
                    .isEqualTo(400);
            assertThat(correctionStatus(admin, checkId,
                    correction(UUID.randomUUID(), 2, first, true, "опис", "Зайвий опис")))
                    .isEqualTo(400);
            assertThat(correctionStatus(admin, checkId,
                    correction(UUID.randomUUID(), 2, first, false, "", "   ")))
                    .isEqualTo(400);
            assertThat(correctionStatus(admin, checkId,
                    correction(UUID.randomUUID(), 2, first, false, "", "x".repeat(1001))))
                    .isEqualTo(400);
            assertThat(correctionStatus(admin, checkId,
                    correction(UUID.randomUUID(), 2, first, false, "x".repeat(1001), "Опис")))
                    .isEqualTo(400);
            Map<String, Object> noRequest = correction(null, 2, first, false, "", "Причина");
            assertThat(correctionStatus(admin, checkId, noRequest)).isEqualTo(400);
            Map<String, Object> noRevision = correction(UUID.randomUUID(), null, first, false,
                    "", "Причина");
            assertThat(correctionStatus(admin, checkId, noRevision)).isEqualTo(400);

            // The journal now exposes the corrected answers for print/report.
            List<Map<String, Object>> journal = journal(admin);
            Map<String, Object> row = journal.stream()
                    .filter(entry -> checkId.toString().equals(entry.get("id"))).findFirst()
                    .orElseThrow();
            assertThat(((Number) row.get("revision")).intValue()).isEqualTo(2);
            JsonNode printedItems = json.readTree((String) row.get("items"));
            assertThat(item(printedItems, first).get("ok").asBoolean()).isFalse();
            assertThat(item(printedItems, first).get("note").asText()).isEqualTo("Не тримає");

            // A missing checklist is a 404 for both reads and writes.
            assertThat(correctionStatus(admin, UUID.randomUUID(),
                    correction(UUID.randomUUID(), 0, first, false, "", "Немає листа")))
                    .isEqualTo(404);
            assertThat(historyStatus(admin, UUID.randomUUID())).isEqualTo(404);

            // HISTORY only reads; CORRECT without HISTORY cannot read or write.
            String hod = getHodToken();
            changeRolePermission(admin, "HEAD_OF_DEPARTMENT", "EQUIPMENT_HISTORY", true);
            try {
                assertThat(historyStatus(hod, checkId)).isEqualTo(200);
                assertThat(correctionStatus(hod, checkId,
                        correction(UUID.randomUUID(), 2, first, true, "", "Без CORRECT")))
                        .isEqualTo(403);
            } finally {
                changeRolePermission(admin, "HEAD_OF_DEPARTMENT", "EQUIPMENT_HISTORY", false);
            }
            changeRolePermission(admin, "HEAD_OF_DEPARTMENT", "EQUIPMENT_CORRECT", true);
            try {
                assertThat(historyStatus(hod, checkId)).isEqualTo(403);
                assertThat(correctionStatus(hod, checkId,
                        correction(UUID.randomUUID(), 2, first, true, "", "Без HISTORY")))
                        .isEqualTo(403);
            } finally {
                changeRolePermission(admin, "HEAD_OF_DEPARTMENT", "EQUIPMENT_CORRECT", false);
            }
        } finally {
            coreJdbc.update("DELETE FROM equipment_check_correction WHERE check_id=?", checkId);
            coreJdbc.update("DELETE FROM equipment_check WHERE id=?", checkId);
        }
    }

    @Test
    void twoDifferentRequestsToOneRevisionLeaveOneChangeAndOneConflict() throws Exception {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        List<CatalogView> roomItems = catalog(admin).stream()
                .filter(item -> item.room() == 1).toList();
        UUID checkId = UUID.randomUUID();
        try {
            assertThat(createCheck(admin, checkId, roomItems)).isEqualTo(204);
            Map<String, Object> left = correction(UUID.randomUUID(), 0, roomItems.get(0).id(),
                    false, "Ліва", "Паралельна корекція");
            Map<String, Object> right = correction(UUID.randomUUID(), 0, roomItems.get(1).id(),
                    false, "Права", "Паралельна корекція");
            List<Integer> statuses = concurrentCorrections(admin, checkId, left, right);
            assertThat(statuses).containsExactlyInAnyOrder(204, 409);
            assertThat(history(admin, checkId)).hasSize(1);
            assertThat(revision(checkId)).isEqualTo(1);
            assertThat(auditCount(checkId)).isEqualTo(1);
        } finally {
            coreJdbc.update("DELETE FROM equipment_check_correction WHERE check_id=?", checkId);
            coreJdbc.update("DELETE FROM equipment_check WHERE id=?", checkId);
        }
    }

    @Test
    void forcedUpdateFailureRollsBackTheHistoryRow() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        List<CatalogView> roomItems = catalog(admin).stream()
                .filter(item -> item.room() == 1).toList();
        UUID checkId = UUID.randomUUID();
        try {
            assertThat(createCheck(admin, checkId, roomItems)).isEqualTo(204);
            coreJdbc.execute("""
                    CREATE OR REPLACE FUNCTION eq530_fail_update() RETURNS trigger AS $$
                    BEGIN RAISE EXCEPTION 'forced correction rollback'; END;
                    $$ LANGUAGE plpgsql
                    """);
            coreJdbc.execute("""
                    CREATE TRIGGER eq530_fail_update BEFORE UPDATE ON equipment_check
                    FOR EACH ROW WHEN (OLD.id = '%s')
                    EXECUTE FUNCTION eq530_fail_update()
                    """.formatted(checkId));
            try {
                int status = correctionStatus(admin, checkId,
                        correction(UUID.randomUUID(), 0, roomItems.get(0).id(), false,
                                "Не збережено", "Примусовий відкат"));
                assertThat(status).isEqualTo(500);
            } finally {
                coreJdbc.execute("DROP TRIGGER IF EXISTS eq530_fail_update ON equipment_check");
                coreJdbc.execute("DROP FUNCTION IF EXISTS eq530_fail_update()");
            }
            assertThat(revision(checkId)).isZero();
            assertThat(correctionCount(checkId)).isZero();
            assertThat(auditCount(checkId)).isZero();
            assertThat(coreJdbc.queryForObject(
                    "SELECT corrected_items::text FROM equipment_check WHERE id=?",
                    String.class, checkId)).isNull();
        } finally {
            coreJdbc.execute("DROP TRIGGER IF EXISTS eq530_fail_update ON equipment_check");
            coreJdbc.execute("DROP FUNCTION IF EXISTS eq530_fail_update()");
            coreJdbc.update("DELETE FROM equipment_check_correction WHERE check_id=?", checkId);
            coreJdbc.update("DELETE FROM equipment_check WHERE id=?", checkId);
        }
    }

    private int createCheck(String token, UUID checkId, List<CatalogView> items) {
        Map<Integer, Boolean> answers = new LinkedHashMap<>();
        items.forEach(item -> answers.put(item.id(), true));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", checkId.toString());
        body.put("room", 1);
        body.put("kind", "weekly");
        body.put("answers", answers);
        body.put("notes", Map.of());
        return restTemplate.exchange("/api/equipment-checks", HttpMethod.POST,
                equipmentEntity(body, token), String.class).getStatusCode().value();
    }

    private Map<String, Object> correction(UUID requestId, Integer revision, int item, boolean ok,
                                           String note, String reason) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requestId", requestId == null ? null : requestId.toString());
        body.put("revision", revision);
        body.put("item", item);
        body.put("ok", ok);
        body.put("note", note);
        body.put("reason", reason);
        return body;
    }

    private int correctionStatus(String token, UUID checkId, Map<String, Object> body) {
        return restTemplate.exchange("/api/equipment-checks/" + checkId + "/corrections",
                HttpMethod.POST, equipmentEntity(body, token), String.class).getStatusCode().value();
    }

    private List<CorrectionView> history(String token, UUID checkId) {
        var response = restTemplate.exchange("/api/equipment-checks/" + checkId + "/corrections",
                HttpMethod.GET, equipmentGet(token), CorrectionView[].class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return Arrays.asList(response.getBody() == null ? new CorrectionView[0] : response.getBody());
    }

    private int historyStatus(String token, UUID checkId) {
        return restTemplate.exchange("/api/equipment-checks/" + checkId + "/corrections",
                HttpMethod.GET, equipmentGet(token), String.class).getStatusCode().value();
    }

    private List<CatalogView> catalog(String token) {
        var response = restTemplate.exchange("/api/equipment-checks/catalog", HttpMethod.GET,
                equipmentGet(token), CatalogView[].class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return Arrays.asList(response.getBody() == null ? new CatalogView[0] : response.getBody());
    }

    private List<Map<String, Object>> journal(String token) {
        String today = LocalDate.now(ZoneId.of("Europe/Kyiv")).toString();
        var response = restTemplate.exchange("/api/equipment-checks?from=" + today + "&to=" + today,
                HttpMethod.GET, equipmentGet(token), List.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody() == null ? List.of() : response.getBody();
    }

    private int revision(UUID checkId) {
        Integer value = coreJdbc.queryForObject(
                "SELECT revision FROM equipment_check WHERE id=?", Integer.class, checkId);
        return value == null ? -1 : value;
    }

    private int correctionCount(UUID checkId) {
        Integer value = coreJdbc.queryForObject(
                "SELECT COUNT(*) FROM equipment_check_correction WHERE check_id=?",
                Integer.class, checkId);
        return value == null ? 0 : value;
    }

    private int auditCount(UUID checkId) {
        Integer value = coreJdbc.queryForObject("""
                SELECT COUNT(*) FROM audit_events e
                JOIN audit_event_targets t ON t.audit_id = e.audit_id
                WHERE e.action='platform.equipment.check.correct'
                  AND t.entity_type='EquipmentCheck' AND t.entity_id=?
                """, Integer.class, checkId.toString());
        return value == null ? 0 : value;
    }

    private JsonNode snapshot(UUID checkId, String column) {
        String value = coreJdbc.queryForObject(
                "SELECT " + column + "::text FROM equipment_check WHERE id=?", String.class, checkId);
        return value == null ? null : json.readTree(value);
    }

    private JsonNode item(JsonNode items, int id) {
        for (JsonNode item : items) {
            if (item.get("id").asInt() == id) {
                return item;
            }
        }
        throw new AssertionError("item not found: " + id);
    }

    private List<Integer> concurrentCorrections(String token, UUID checkId,
                                                Map<String, Object> left,
                                                Map<String, Object> right) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<Integer> first = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return correctionStatus(token, checkId, left);
            });
            Future<Integer> second = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return correctionStatus(token, checkId, right);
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