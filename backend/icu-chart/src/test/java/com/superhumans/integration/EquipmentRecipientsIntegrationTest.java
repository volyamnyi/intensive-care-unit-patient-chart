package com.superhumans.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.superhumans.equipment.EquipmentFeatureGate;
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
 * #535: two independent recipient lists. Covers normalization (semicolon,
 * CRLF, trim, dedup preserving spelling), field-specific 400, separate
 * recipients revision, stale/concurrent 409, schedule/recipients independence,
 * permissions and the absence of addresses in audit.
 */
class EquipmentRecipientsIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    @Qualifier("coreJdbcTemplate")
    private JdbcTemplate coreJdbc;

    @Autowired
    private EquipmentFeatureGate gate;

    public record Recipients(String faults, String missed, Integer revision) {
    }

    public record ScheduleView(String reminderTime, int revision, int checkDay, int reminderDay,
                               String nextCheck, String reminderFor, String nextReminder) {
    }

    @Test
    void normalizationFieldErrorsRevisionsAndAudit() throws Exception {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        resetSchedule();
        int auditBefore = recipientsAuditCount();
        try {
            Recipients empty = recipients(admin);
            assertThat(empty.faults()).isEmpty();
            assertThat(empty.missed()).isEmpty();
            assertThat(empty.revision()).isZero();
            int scheduleRevisionBefore = schedule(admin).revision();

            Recipients saved = update(admin, recipientsBody(
                    "A@example.org; a@example.org\r\nB@example.org; ; ",
                    "C@example.org; c@example.org", 0));
            assertThat(saved.faults()).isEqualTo("A@example.org; B@example.org");
            assertThat(saved.missed()).isEqualTo("C@example.org");
            assertThat(saved.revision()).isEqualTo(1);
            assertThat(schedule(admin).revision()).isEqualTo(scheduleRevisionBefore);
            assertThat(recipientsAuditCount()).isEqualTo(auditBefore + 1);

            // A bad second field leaves the first list untouched.
            int status = updateStatus(admin, recipientsBody("Changed@example.org", "not-an-email", 1));
            assertThat(status).isEqualTo(400);
            Map<String, Object> error = updateError(admin,
                    recipientsBody("Changed@example.org", "not-an-email", 1));
            assertThat(error.get("code")).isEqualTo("EQUIPMENT_RECIPIENTS_INVALID");
            assertThat(error.get("field")).isEqualTo("missed");
            assertThat(recipients(admin).faults()).isEqualTo("A@example.org; B@example.org");
            assertThat(recipients(admin).missed()).isEqualTo("C@example.org");
            assertThat(recipientsAuditCount()).isEqualTo(auditBefore + 1);

            // A bad first field is marked as faults and changes nothing.
            Map<String, Object> faultsError = updateError(admin,
                    recipientsBody("a@example.org,b@example.org", "still@example.org", 1));
            assertThat(faultsError.get("field")).isEqualTo("faults");
            assertThat(recipients(admin).faults()).isEqualTo("A@example.org; B@example.org");

            // The same address may be in both lists.
            Recipients shared = update(admin, recipientsBody("same@example.org",
                    "same@example.org", 1));
            assertThat(shared.faults()).isEqualTo("same@example.org");
            assertThat(shared.missed()).isEqualTo("same@example.org");
            assertThat(shared.revision()).isEqualTo(2);

            // Empty strings clear both lists.
            Recipients cleared = update(admin, recipientsBody("", "", 2));
            assertThat(cleared.faults()).isEmpty();
            assertThat(cleared.missed()).isEmpty();
            assertThat(cleared.revision()).isEqualTo(3);

            // Stale revision is a conflict and does not overwrite.
            assertThat(updateStatus(admin, recipientsBody("late@example.org", "", 2))).isEqualTo(409);
            assertThat(recipients(admin).revision()).isEqualTo(3);

            // Two editors on the same revision: one wins, one gets 409.
            List<Integer> statuses = concurrentUpdates(admin,
                    recipientsBody("one@example.org", "", 3),
                    recipientsBody("two@example.org", "", 3));
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
            assertThat(recipients(admin).revision()).isEqualTo(4);
            assertThat(recipientsAuditCount()).isEqualTo(auditBefore + 4);

            // Invalid shapes never touch the row.
            assertThat(updateStatus(admin, recipientsBody("Name <a@example.org>", "", 4)))
                    .isEqualTo(400);
            assertThat(updateStatus(admin, recipientsBody("a b@example.org", "", 4)))
                    .isEqualTo(400);
            assertThat(updateStatus(admin, Map.of("faults", "a@example.org", "revision", 4)))
                    .isEqualTo(400);
            assertThat(updateStatus(admin, recipientsBody("a@example.org", "", null)))
                    .isEqualTo(400);

            // Addresses never reach the append-only audit payload.
            assertThat(coreJdbc.queryForObject("""
                    SELECT COUNT(*) FROM audit_events
                    WHERE action='platform.equipment.recipients.change'
                      AND event_payload::text LIKE '%@%'
                    """, Integer.class)).isZero();

            // MANAGE is required for both read and write.
            String doctor = getDoctorToken();
            assertThat(recipientsStatus(doctor)).isEqualTo(403);
            assertThat(updateStatus(doctor, recipientsBody("doctor@example.org", "", 4)))
                    .isEqualTo(403);
            changeRolePermission(admin, "DOCTOR", "EQUIPMENT_MANAGE", true);
            try {
                assertThat(recipientsStatus(doctor)).isEqualTo(200);
            } finally {
                changeRolePermission(admin, "DOCTOR", "EQUIPMENT_MANAGE", false);
            }
        } finally {
            resetSchedule();
        }
    }

    @Test
    void scheduleAndRecipientsKeepIndependentRevisions() throws Exception {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        resetSchedule();
        try {
            Map<String, Object> scheduleBody = new LinkedHashMap<>();
            scheduleBody.put("checkDay", 3);
            scheduleBody.put("reminderDay", 4);
            scheduleBody.put("reminderTime", "10:30");
            scheduleBody.put("revision", 0);
            List<Integer> statuses = concurrent(
                    () -> scheduleUpdateStatus(admin, scheduleBody),
                    () -> updateStatus(admin, recipientsBody("fault@example.org",
                            "missed@example.org", 0)));
            assertThat(statuses).containsExactly(200, 200);
            ScheduleView schedule = schedule(admin);
            assertThat(schedule.revision()).isEqualTo(1);
            assertThat(schedule.checkDay()).isEqualTo(3);
            assertThat(schedule.reminderDay()).isEqualTo(4);
            assertThat(schedule.reminderTime()).isEqualTo("10:30");
            Recipients recipients = recipients(admin);
            assertThat(recipients.revision()).isEqualTo(1);
            assertThat(recipients.faults()).isEqualTo("fault@example.org");
            assertThat(recipients.missed()).isEqualTo("missed@example.org");
        } finally {
            resetSchedule();
        }
    }

    private void resetSchedule() {
        coreJdbc.update("""
                UPDATE equipment_check_schedule
                SET reminder_time='09:00', check_day=1, reminder_day=2, revision=0,
                    fault_recipients='', missed_recipients='', recipients_revision=0
                WHERE singleton
                """);
        coreJdbc.update("DELETE FROM equipment_check_day_history");
    }

    private Recipients recipients(String token) {
        var response = restTemplate.exchange("/api/equipment-checks/schedule/recipients",
                HttpMethod.GET, equipmentGet(token), Recipients.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    private int recipientsStatus(String token) {
        return restTemplate.exchange("/api/equipment-checks/schedule/recipients", HttpMethod.GET,
                equipmentGet(token), String.class).getStatusCode().value();
    }

    private Recipients update(String token, Map<String, Object> body) {
        var response = restTemplate.exchange("/api/equipment-checks/schedule/recipients",
                HttpMethod.PUT, equipmentEntity(body, token), Recipients.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    private int updateStatus(String token, Map<String, Object> body) {
        return restTemplate.exchange("/api/equipment-checks/schedule/recipients", HttpMethod.PUT,
                equipmentEntity(body, token), String.class).getStatusCode().value();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> updateError(String token, Map<String, Object> body) {
        var response = restTemplate.exchange("/api/equipment-checks/schedule/recipients",
                HttpMethod.PUT, equipmentEntity(body, token), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        return response.getBody() == null ? Map.of() : (Map<String, Object>) response.getBody();
    }

    private ScheduleView schedule(String token) {
        var response = restTemplate.exchange("/api/equipment-checks/schedule", HttpMethod.GET,
                equipmentGet(token), ScheduleView.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    private int scheduleUpdateStatus(String token, Map<String, Object> body) {
        return restTemplate.exchange("/api/equipment-checks/schedule", HttpMethod.PUT,
                equipmentEntity(body, token), String.class).getStatusCode().value();
    }

    private Map<String, Object> recipientsBody(String faults, String missed, Integer revision) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("faults", faults);
        body.put("missed", missed);
        body.put("revision", revision);
        return body;
    }

    private int recipientsAuditCount() {
        Integer value = coreJdbc.queryForObject("""
                SELECT COUNT(*) FROM audit_events
                WHERE action='platform.equipment.recipients.change'
                """, Integer.class);
        return value == null ? 0 : value;
    }

    private List<Integer> concurrentUpdates(String token, Map<String, Object> left,
                                            Map<String, Object> right) throws Exception {
        return concurrent(() -> updateStatus(token, left), () -> updateStatus(token, right));
    }

    private List<Integer> concurrent(java.util.concurrent.Callable<Integer> left,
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