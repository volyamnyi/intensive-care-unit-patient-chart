package com.superhumans.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.superhumans.equipment.EquipmentFeatureGate;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

/**
 * #533: weekly schedule API, revision conflicts, check-day history and the
 * read/preview/write permission split. Exact date arithmetic lives in the pure
 * fixed-clock unit test; this class proves persistence, same-date history and
 * the absence of writes from preview.
 */
class EquipmentScheduleIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    @Qualifier("coreJdbcTemplate")
    private JdbcTemplate coreJdbc;

    @Autowired
    private EquipmentFeatureGate gate;

    public record ScheduleView(String reminderTime, int revision, int checkDay, int reminderDay,
                               String nextCheck, String reminderFor, String nextReminder) {
    }

    @Test
    void scheduleRevisionHistoryAndPermissions() throws Exception {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        String doctor = getDoctorToken();
        resetSchedule();
        int auditBefore = auditCount();
        try {
            // A reader without a permission cannot see the schedule.
            assertThat(readStatus(doctor)).isEqualTo(403);
            assertThat(previewStatus(doctor, 1, 2, "09:00")).isEqualTo(403);
            assertThat(updateStatus(doctor, updateBody(1, 2, "09:00", 0))).isEqualTo(403);

            changeRolePermission(admin, "DOCTOR", "EQUIPMENT_CHECK", true);
            try {
                assertThat(readStatus(doctor)).isEqualTo(200);
                assertThat(previewStatus(doctor, 1, 2, "09:00")).isEqualTo(403);
                assertThat(updateStatus(doctor, updateBody(1, 2, "09:00", 0))).isEqualTo(403);
            } finally {
                changeRolePermission(admin, "DOCTOR", "EQUIPMENT_CHECK", false);
            }
            changeRolePermission(admin, "DOCTOR", "EQUIPMENT_MANAGE", true);
            try {
                assertThat(previewStatus(doctor, 2, 3, "10:00")).isEqualTo(200);
                assertThat(updateStatus(doctor, updateBody(2, 3, "10:00", 0))).isEqualTo(200);
            } finally {
                changeRolePermission(admin, "DOCTOR", "EQUIPMENT_MANAGE", false);
            }
            // Reset after the doctor's write before measuring the admin flow.
            resetSchedule();
            auditBefore = auditCount();

            ScheduleView initial = read(admin);
            assertThat(initial.revision()).isZero();
            assertThat(initial.checkDay()).isEqualTo(1);
            assertThat(initial.reminderDay()).isEqualTo(2);
            assertThat(initial.reminderTime()).isEqualTo("09:00");
            assertThat(initial.nextCheck()).matches("\\d{4}-\\d{2}-\\d{2}");
            assertThat(initial.reminderFor()).matches("\\d{4}-\\d{2}-\\d{2}");
            assertThat(initial.nextReminder())
                    .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}[+-]\\d{2}:\\d{2}");

            // Preview is a read: no revision/history/audit change.
            ScheduleView draft = preview(admin, 3, 4, "10:30");
            assertThat(draft.checkDay()).isEqualTo(3);
            assertThat(draft.reminderDay()).isEqualTo(4);
            assertThat(draft.reminderTime()).isEqualTo("10:30");
            assertThat(read(admin).revision()).isZero();
            assertThat(historyCount()).isZero();
            assertThat(auditCount()).isEqualTo(auditBefore);

            ScheduleView saved = update(admin, updateBody(3, 4, "10:30", 0));
            assertThat(saved.revision()).isEqualTo(1);
            assertThat(saved.checkDay()).isEqualTo(3);
            assertThat(saved.reminderDay()).isEqualTo(4);
            assertThat(saved.reminderTime()).isEqualTo("10:30");
            assertThat(historyCount()).isEqualTo(1);
            assertThat(historyFor(today())).isEqualTo(3);
            assertThat(auditCount()).isEqualTo(auditBefore + 1);

            // Time-only and reminder-day-only updates must not rewrite the history.
            ScheduleView timeOnly = update(admin,
                    updateBody(null, null, "11:15", 1));
            assertThat(timeOnly.revision()).isEqualTo(2);
            assertThat(timeOnly.checkDay()).isEqualTo(3);
            assertThat(timeOnly.reminderDay()).isEqualTo(4);
            assertThat(historyCount()).isEqualTo(1);
            assertThat(historyFor(today())).isEqualTo(3);

            ScheduleView reminderOnly = update(admin,
                    updateBody(null, 5, "11:30", 2));
            assertThat(reminderOnly.revision()).isEqualTo(3);
            assertThat(reminderOnly.checkDay()).isEqualTo(3);
            assertThat(reminderOnly.reminderDay()).isEqualTo(5);
            assertThat(historyCount()).isEqualTo(1);
            assertThat(historyFor(today())).isEqualTo(3);
            assertThat(auditCount()).isEqualTo(auditBefore + 3);

            // A second check-day change on the same Kyiv date updates the row.
            ScheduleView sameDay = update(admin, updateBody(4, null, "11:30", 3));
            assertThat(sameDay.revision()).isEqualTo(4);
            assertThat(sameDay.checkDay()).isEqualTo(4);
            assertThat(historyCount()).isEqualTo(1);
            assertThat(historyFor(today())).isEqualTo(4);
            assertThat(auditCount()).isEqualTo(auditBefore + 4);

            // Two editors on the same revision: one wins, one gets 409.
            List<Integer> statuses = concurrentUpdates(admin,
                    updateBody(5, null, "11:30", 4),
                    updateBody(6, null, "11:30", 4));
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
            ScheduleView winner = read(admin);
            assertThat(winner.revision()).isEqualTo(5);
            assertThat(winner.checkDay()).isIn(5, 6);
            assertThat(historyCount()).isEqualTo(1);
            assertThat(historyFor(today())).isEqualTo(winner.checkDay());
            assertThat(auditCount()).isEqualTo(auditBefore + 5);

            // A stale revision and invalid values never overwrite the winner.
            assertThat(updateStatus(admin, updateBody(1, 2, "09:00", 4))).isEqualTo(409);
            assertThat(read(admin).revision()).isEqualTo(5);
            assertThat(updateStatus(admin, updateBody(1, null, "09:00", null))).isEqualTo(400);
            assertThat(updateStatus(admin, updateBody(1, null, "09:00", -1))).isEqualTo(400);
            assertThat(updateStatus(admin, updateBody(0, null, "09:00", 5))).isEqualTo(400);
            assertThat(updateStatus(admin, updateBody(8, null, "09:00", 5))).isEqualTo(400);
            assertThat(updateStatus(admin, updateBody(1, null, "24:00", 5))).isEqualTo(400);
            assertThat(updateStatus(admin, updateBody(1, null, "9:00", 5))).isEqualTo(400);
            assertThat(previewStatus(admin, 0, 2, "09:00")).isEqualTo(400);
            assertThat(previewStatus(admin, 8, 2, "09:00")).isEqualTo(400);
            assertThat(previewStatus(admin, 1, 2, "24:00")).isEqualTo(400);

            // A past history row survives a new effective date.
            coreJdbc.update("""
                    INSERT INTO equipment_check_day_history(effective_date, check_day)
                    VALUES (?, 2) ON CONFLICT(effective_date) DO UPDATE SET check_day=2
                    """, LocalDate.of(2026, 12, 1));
            ScheduleView past = update(admin, updateBody(3, null, "11:30", 5));
            assertThat(past.revision()).isEqualTo(6);
            assertThat(historyCount()).isEqualTo(2);
            assertThat(historyFor(LocalDate.of(2026, 12, 1))).isEqualTo(2);
            assertThat(historyFor(today())).isEqualTo(3);
            assertThat(auditCount()).isEqualTo(auditBefore + 6);
        } finally {
            resetSchedule();
        }
    }

    private void resetSchedule() {
        coreJdbc.update("""
                UPDATE equipment_check_schedule
                SET reminder_time='09:00', check_day=1, reminder_day=2, revision=0
                WHERE singleton
                """);
        coreJdbc.update("DELETE FROM equipment_check_day_history");
    }

    private ScheduleView read(String token) {
        var response = restTemplate.exchange("/api/equipment-checks/schedule", HttpMethod.GET,
                equipmentGet(token), ScheduleView.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    private int readStatus(String token) {
        return restTemplate.exchange("/api/equipment-checks/schedule", HttpMethod.GET,
                equipmentGet(token), String.class).getStatusCode().value();
    }

    private ScheduleView preview(String token, int checkDay, int reminderDay, String time) {
        var response = restTemplate.exchange(
                "/api/equipment-checks/schedule/preview?checkDay=" + checkDay
                        + "&reminderDay=" + reminderDay + "&time=" + time,
                HttpMethod.GET, equipmentGet(token), ScheduleView.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    private int previewStatus(String token, int checkDay, int reminderDay, String time) {
        return restTemplate.exchange(
                "/api/equipment-checks/schedule/preview?checkDay=" + checkDay
                        + "&reminderDay=" + reminderDay + "&time=" + time,
                HttpMethod.GET, equipmentGet(token), String.class).getStatusCode().value();
    }

    private ScheduleView update(String token, Map<String, Object> body) {
        var response = restTemplate.exchange("/api/equipment-checks/schedule", HttpMethod.PUT,
                equipmentEntity(body, token), ScheduleView.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    private int updateStatus(String token, Map<String, Object> body) {
        return restTemplate.exchange("/api/equipment-checks/schedule", HttpMethod.PUT,
                equipmentEntity(body, token), String.class).getStatusCode().value();
    }

    private Map<String, Object> updateBody(Integer checkDay, Integer reminderDay, String time,
                                           Integer revision) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("checkDay", checkDay);
        body.put("reminderDay", reminderDay);
        body.put("reminderTime", time);
        body.put("revision", revision);
        return body;
    }

    private int historyCount() {
        Integer value = coreJdbc.queryForObject(
                "SELECT COUNT(*) FROM equipment_check_day_history", Integer.class);
        return value == null ? 0 : value;
    }

    private int historyFor(LocalDate date) {
        List<Integer> values = coreJdbc.queryForList(
                "SELECT check_day FROM equipment_check_day_history WHERE effective_date=?",
                Integer.class, date);
        return values.isEmpty() ? -1 : values.get(0);
    }

    private int auditCount() {
        Integer value = coreJdbc.queryForObject("""
                SELECT COUNT(*) FROM audit_events e
                JOIN audit_event_targets t ON t.audit_id = e.audit_id
                WHERE e.action='platform.equipment.schedule.change'
                  AND t.entity_type='EquipmentSchedule' AND t.entity_id='singleton'
                """, Integer.class);
        return value == null ? 0 : value;
    }

    private LocalDate today() {
        return LocalDate.now(ZoneId.of("Europe/Kyiv"));
    }

    private List<Integer> concurrentUpdates(String token, Map<String, Object> left,
                                            Map<String, Object> right) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<Integer> first = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return updateStatus(token, left);
            });
            Future<Integer> second = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return updateStatus(token, right);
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