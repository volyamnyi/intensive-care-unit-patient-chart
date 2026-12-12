package com.superhumans.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.superhumans.equipment.EquipmentFeatureGate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * #525: admin-owned personal equipment access. Covers NONE/WORKER/MANAGER,
 * role-grant preservation, two users of the same role, concurrent revision
 * conflicts, history/audit atomicity and non-admin denial.
 */
class EquipmentAccessIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    @Qualifier("coreJdbcTemplate")
    private JdbcTemplate coreJdbc;

    @Autowired
    private EquipmentFeatureGate gate;

    public record MemberView(long id, String name, String login, String level, int revision) {
    }

    @Test
    void adminManagesAccessAndConcurrentUpdatesStayConsistent() throws Exception {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String admin = getAdminToken();
        String doctor1 = getDoctorToken();
        Long doctor1Id = doctorUserId;
        String doctor2 = loginAs("doctor2", "doctor123");
        Long doctor2Id = loginUserId("doctor2", "doctor123");
        assertThat(doctor1Id).isNotNull();
        assertThat(doctor2Id).isNotNull();

        coreJdbc.update("UPDATE users SET equipment_access='NONE', equipment_access_revision=0 "
                + "WHERE id IN (?,?)", doctor1Id, doctor2Id);
        coreJdbc.update("DELETE FROM equipment_access_change WHERE user_id IN (?,?)",
                doctor1Id, doctor2Id);
        long auditBefore = auditCount(doctor2Id);
        changeRolePermission(admin, "DOCTOR", "EQUIPMENT_HISTORY", true);
        try {
            MemberView[] initial = list(admin);
            assertThat(Arrays.stream(initial).map(MemberView::id))
                    .contains(doctor1Id, doctor2Id)
                    // AUDITOR is outside the equipment role ceiling.
                    .doesNotContain(17L);

            assertThat(put(admin, doctor1Id, "WORKER", 0)).isEqualTo(204);
            MemberView worker = find(list(admin), doctor1Id);
            assertThat(worker.level()).isEqualTo("WORKER");
            assertThat(worker.revision()).isEqualTo(1);

            assertThat(put(admin, doctor1Id, "MANAGER", 1)).isEqualTo(204);
            assertThat(find(list(admin), doctor1Id))
                    .extracting(MemberView::level, MemberView::revision)
                    .containsExactly("MANAGER", 2);

            assertThat(put(admin, doctor1Id, "NONE", 2)).isEqualTo(204);
            assertThat(find(list(admin), doctor1Id))
                    .extracting(MemberView::level, MemberView::revision)
                    .containsExactly("NONE", 3);

            // Same role, different personal levels: one sees more than the other.
            assertThat(put(admin, doctor2Id, "WORKER", 0)).isEqualTo(204);
            assertThat(myPermissions(doctor2)).contains("EQUIPMENT_CHECK");
            // The personal level does not replace the general role grant.
            assertThat(myPermissions(doctor1)).contains("EQUIPMENT_HISTORY")
                    .doesNotContain("EQUIPMENT_CHECK");

            // Two tabs with the same revision: exactly one accepted update.
            List<Integer> statuses = concurrentPut(admin, doctor2Id, "MANAGER", "NONE", 1);
            assertThat(statuses).containsExactlyInAnyOrder(204, 409);
            assertThat(find(list(admin), doctor2Id).revision()).isEqualTo(2);
            assertThat(historyCount(doctor2Id)).isEqualTo(2);
            assertThat(auditCount(doctor2Id)).isEqualTo(auditBefore + 2);

            // Expected client errors stay canonical, not 500.
            assertThat(put(admin, doctor2Id, "INVALID", 2)).isEqualTo(400);
            assertThat(put(admin, doctor2Id, "NONE", 1)).isEqualTo(409);
            String currentLevel = find(list(admin), doctor2Id).level();
            String opposite = "MANAGER".equals(currentLevel) ? "NONE" : "MANAGER";
            assertThat(put(admin, doctor2Id, opposite, 2)).isEqualTo(204);
            assertThat(historyCount(doctor2Id)).isEqualTo(3);
            assertThat(auditCount(doctor2Id)).isEqualTo(auditBefore + 3);
        } finally {
            changeRolePermission(admin, "DOCTOR", "EQUIPMENT_HISTORY", false);
            coreJdbc.update("UPDATE users SET equipment_access='NONE', equipment_access_revision=0 "
                    + "WHERE id IN (?,?)", doctor1Id, doctor2Id);
            coreJdbc.update("DELETE FROM equipment_access_change WHERE user_id IN (?,?)",
                    doctor1Id, doctor2Id);
        }
    }

    @Test
    void nonAdminRolesCannotReadOrWritePersonalAccess() {
        Assumptions.assumeTrue(gate.enabled(), "equipment feature is OFF outside the target branch");
        String hod = getHodToken();
        String nurse = getNurseToken();

        assertThat(getStatus(hod)).isEqualTo(403);
        assertThat(getStatus(nurse)).isEqualTo(403);
        assertThat(put(hod, 11L, "MANAGER", 0)).isEqualTo(403);
        assertThat(put(nurse, 11L, "MANAGER", 0)).isEqualTo(403);
    }

    private List<Integer> concurrentPut(String admin, long userId, String levelA, String levelB,
                                        int revision) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<Integer> first = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return put(admin, userId, levelA, revision);
            });
            Future<Integer> second = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return put(admin, userId, levelB, revision);
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            statuses.add(first.get(10, TimeUnit.SECONDS));
            statuses.add(second.get(10, TimeUnit.SECONDS));
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    private MemberView[] list(String token) {
        var res = restTemplate.exchange("/api/equipment-checks/access", HttpMethod.GET,
                equipmentGet(token), MemberView[].class);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        return res.getBody() == null ? new MemberView[0] : res.getBody();
    }

    private int getStatus(String token) {
        return restTemplate.exchange("/api/equipment-checks/access", HttpMethod.GET,
                equipmentGet(token), String.class).getStatusCode().value();
    }

    private int put(String token, long userId, String level, int revision) {
        return restTemplate.exchange("/api/equipment-checks/access/" + userId, HttpMethod.PUT,
                equipmentEntity(Map.of("level", level, "revision", revision), token),
                String.class).getStatusCode().value();
    }

    private Set<String> myPermissions(String token) {
        var res = restTemplate.exchange("/api/users/me/permissions", HttpMethod.GET,
                authGet(token), String[].class);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        return Set.copyOf(Arrays.asList(res.getBody() == null ? new String[0] : res.getBody()));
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
        var res = restTemplate.exchange("/api/admin/permissions", HttpMethod.PUT,
                authEntity(Map.of("role", role, "permissionCode", code, "granted", granted), admin),
                String.class);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private MemberView find(MemberView[] members, long id) {
        return Arrays.stream(members).filter(member -> member.id() == id).findFirst().orElseThrow();
    }

    private long historyCount(long userId) {
        Long value = coreJdbc.queryForObject(
                "SELECT COUNT(*) FROM equipment_access_change WHERE user_id=?", Long.class, userId);
        return value == null ? 0 : value;
    }

    private long auditCount(long userId) {
        Long value = coreJdbc.queryForObject("""
                SELECT COUNT(*) FROM audit_events e
                JOIN audit_event_targets t ON t.audit_id = e.audit_id
                WHERE e.action='platform.equipment.access.change'
                  AND t.entity_type='User' AND t.entity_id=?
                """, Long.class, Long.toString(userId));
        return value == null ? 0 : value;
    }
}