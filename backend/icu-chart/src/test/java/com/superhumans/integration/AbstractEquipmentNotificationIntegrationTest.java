package com.superhumans.integration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;

import com.superhumans.equipment.EquipmentFeatureGate;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessagePreparator;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;

/**
 * Synthetic weekly-check fixture shared by the #537 manual send tests. One worn
 * item in room 971 gives a fault letter; room 972 has no weekly check and gives
 * the single missed letter for 2026-12-06. The mail transport is a mock that
 * prepares a real {@link MimeMessage}; no SMTP is contacted.
 */
abstract class AbstractEquipmentNotificationIntegrationTest extends AbstractIntegrationTest {

    protected static final int ROOM_WITH_FAULT = 971;
    protected static final int ROOM_WITHOUT_CHECK = 972;
    protected static final int ITEM_WITH_FAULT = 971001;
    protected static final String CHECK_DAY = "2026-12-06";
    protected static final String RECIPIENT = "recipient@example.org";

    @Autowired
    @Qualifier("coreJdbcTemplate")
    protected JdbcTemplate coreJdbc;

    @Autowired
    protected EquipmentFeatureGate gate;

    @Autowired
    protected ObjectMapper json;

    @MockitoBean
    protected JavaMailSender mailSender;

    protected final List<MimeMessage> sent = new ArrayList<>();

    public record Letter(String subject, String body) {
    }

    public record Preview(LocalDate day, String reminderAt, LocalDate checkFor,
                          String faultRecipients, String missedRecipients, List<Letter> faults,
                          Letter missed, boolean applicable) {
    }

    @BeforeEach
    void prepareMailTransport() {
        reset(mailSender);
        sent.clear();
        doAnswer(invocation -> {
            MimeMessagePreparator preparator = invocation.getArgument(0);
            MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
            preparator.prepare(message);
            sent.add(message);
            return null;
        }).when(mailSender).send(any(MimeMessagePreparator.class));
    }

    protected void assumeEnabled() {
        Assumptions.assumeTrue(gate.enabled(),
                "equipment feature is OFF outside the target branch");
    }

    protected void resetData() {
        coreJdbc.update("""
                DELETE FROM equipment_check_correction
                WHERE check_id IN (SELECT id FROM equipment_check WHERE room_id IN (?, ?))
                """, ROOM_WITH_FAULT, ROOM_WITHOUT_CHECK);
        coreJdbc.update("DELETE FROM equipment_check WHERE room_id IN (?, ?)",
                ROOM_WITH_FAULT, ROOM_WITHOUT_CHECK);
        coreJdbc.update("DELETE FROM equipment_item WHERE room_id IN (?, ?)",
                ROOM_WITH_FAULT, ROOM_WITHOUT_CHECK);
        coreJdbc.update("DELETE FROM equipment_room WHERE id IN (?, ?)",
                ROOM_WITH_FAULT, ROOM_WITHOUT_CHECK);
        coreJdbc.update("""
                INSERT INTO equipment_room(id, name)
                VALUES (?, 'Тестова кімната 971'), (?, 'Тестова кімната 972')
                """, ROOM_WITH_FAULT, ROOM_WITHOUT_CHECK);
        coreJdbc.update("""
                INSERT INTO equipment_item(id, room_id, name, active)
                VALUES (?, ?, 'Обладнання 971001', TRUE)
                """, ITEM_WITH_FAULT, ROOM_WITH_FAULT);
        coreJdbc.update("DELETE FROM equipment_check_day_history");
        coreJdbc.update("""
                INSERT INTO equipment_check_day_history(effective_date, check_day)
                VALUES ('2026-12-01', 7)
                """);
        coreJdbc.update("""
                UPDATE equipment_check_schedule
                SET check_day = 7, reminder_day = 7, reminder_time = '10:00', revision = 0,
                    fault_recipients = 'fault@example.org',
                    missed_recipients = 'missed@example.org', recipients_revision = 0
                WHERE singleton
                """);
        faultObservation();
    }

    protected void faultObservation() {
        getAdminToken();
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", ITEM_WITH_FAULT);
        item.put("name", "Обладнання 971001");
        item.put("ok", false);
        item.put("note", "Не тримає фіксацію");
        String items = json.writeValueAsString(List.of(item));
        coreJdbc.update("""
                INSERT INTO equipment_check(id, created_at, user_id, full_name, room_id,
                    room_name, kind, items)
                VALUES (?, ?::timestamptz, ?, 'Адміністратор', ?, ?, 'weekly', ?::jsonb)
                """, UUID.randomUUID(), "2026-12-06T09:00:00+02:00", adminUserId,
                ROOM_WITH_FAULT, "Тестова кімната 971", items);
    }

    protected Preview preview(String token, String day) {
        var response = restTemplate.exchange(
                "/api/equipment-checks/schedule/notifications?day=" + day,
                HttpMethod.GET, equipmentGet(token), Preview.class);
        if (response.getStatusCode() != HttpStatus.OK || response.getBody() == null) {
            throw new IllegalStateException("Preview was not available: "
                    + response.getStatusCode());
        }
        return response.getBody();
    }

    protected int sendStatus(String token, String day, String recipient, Letter letter) {
        Map<String, Object> letterBody = new LinkedHashMap<>();
        letterBody.put("subject", letter == null ? null : letter.subject());
        letterBody.put("body", letter == null ? null : letter.body());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("day", day);
        body.put("recipient", recipient);
        body.put("letter", letterBody);
        return restTemplate.exchange(
                "/api/equipment-checks/schedule/notifications/test",
                HttpMethod.POST, equipmentEntity(body, token), String.class)
                .getStatusCode().value();
    }

    protected int scheduleUpdateStatus(String token, String time) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("checkDay", 7);
        body.put("reminderDay", 7);
        body.put("reminderTime", time);
        body.put("revision", 0);
        return restTemplate.exchange("/api/equipment-checks/schedule", HttpMethod.PUT,
                equipmentEntity(body, token), String.class).getStatusCode().value();
    }

    protected int auditCount() {
        return coreJdbc.queryForObject("""
                SELECT COUNT(*) FROM audit_events
                WHERE action = 'platform.equipment.notification.test'
                """, Integer.class);
    }

    protected int auditFailureCount(String errorCode) {
        return coreJdbc.queryForObject("""
                SELECT COUNT(*) FROM audit_events
                WHERE action = 'platform.equipment.notification.test'
                  AND outcome = 'FAILURE'
                  AND event_payload->>'errorCode' = ?
                """, Integer.class, errorCode);
    }

    protected HttpEntity<Void> equipmentGet(String token) {
        return new HttpEntity<>(null, equipmentHeaders(token));
    }

    protected <T> HttpEntity<T> equipmentEntity(T body, String token) {
        return new HttpEntity<>(body, equipmentHeaders(token));
    }

    protected HttpHeaders equipmentHeaders(String token) {
        HttpHeaders headers = authHeaders(token);
        headers.set("X-Equipment-Build-Sha", gate.buildSha());
        return headers;
    }
}