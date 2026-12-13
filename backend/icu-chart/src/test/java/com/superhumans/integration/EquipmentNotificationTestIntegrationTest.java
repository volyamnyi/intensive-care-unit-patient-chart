package com.superhumans.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import jakarta.mail.Message;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.MimeMessagePreparator;
import org.springframework.test.context.TestPropertySource;

/**
 * #537: the confirmed manual test send. A configured sender and a mock
 * transport let both letter kinds be verified down to the prepared MIME
 * message; invalid input, missing permission and a stale letter never reach
 * the transport, and a transport failure is reported without a retry.
 */
@TestPropertySource(properties = {
        "spring.mail.username=equipment@example.org",
        "management.health.mail.enabled=false"
})
class EquipmentNotificationTestIntegrationTest extends AbstractEquipmentNotificationIntegrationTest {

    @Test
    void sendsBothLetterKindsAfterAFreshPreviewMatch() throws Exception {
        assumeEnabled();
        String admin = getAdminToken();
        resetData();
        try {
            Preview preview = preview(admin, CHECK_DAY);
            assertThat(preview.faults()).hasSize(1);
            assertThat(preview.missed()).isNotNull();
            assertThat(preview.missed().body()).contains("Тестова кімната 972");
            assertThat(sent).isEmpty();

            int auditBefore = auditCount();
            assertThat(sendStatus(admin, CHECK_DAY, RECIPIENT, preview.faults().get(0)))
                    .isEqualTo(204);
            assertThat(sent).hasSize(1);
            assertLetter(sent.get(0), preview.faults().get(0));

            assertThat(sendStatus(admin, CHECK_DAY, RECIPIENT, preview.missed()))
                    .isEqualTo(204);
            assertThat(sent).hasSize(2);
            assertLetter(sent.get(1), preview.missed());
            assertThat(auditCount()).isEqualTo(auditBefore + 2);

            // The audit fact carries the day and outcome, never the address or text.
            assertThat(coreJdbc.queryForObject("""
                    SELECT COUNT(*) FROM audit_events
                    WHERE action = 'platform.equipment.notification.test'
                      AND (event_payload::text LIKE '%@%'
                        OR event_payload::text LIKE '%Несправність%'
                        OR event_payload::text LIKE '%Тестова кімната%')
                    """, Integer.class)).isZero();
        } finally {
            resetData();
        }
    }

    @Test
    void validationPermissionAndAStaleLetterNeverReachTheTransport() {
        assumeEnabled();
        String admin = getAdminToken();
        resetData();
        try {
            Preview preview = preview(admin, CHECK_DAY);
            Letter fault = preview.faults().get(0);
            int auditBefore = auditCount();

            assertThat(sendStatus(admin, CHECK_DAY, null, fault)).isEqualTo(400);
            assertThat(sendStatus(admin, CHECK_DAY, "", fault)).isEqualTo(400);
            assertThat(sendStatus(admin, CHECK_DAY, "one@example.org, two@example.org", fault))
                    .isEqualTo(400);
            assertThat(sendStatus(admin, CHECK_DAY, "Name <one@example.org>", fault))
                    .isEqualTo(400);
            assertThat(sendStatus(admin, null, RECIPIENT, fault)).isEqualTo(400);
            assertThat(sent).isEmpty();

            String doctor = getDoctorToken();
            assertThat(sendStatus(doctor, CHECK_DAY, RECIPIENT, fault)).isEqualTo(403);
            assertThat(sent).isEmpty();

            // The check is corrected at its original time: the old fault letter is stale.
            coreJdbc.update("""
                    UPDATE equipment_check
                    SET corrected_items = jsonb_build_array(jsonb_build_object(
                        'id', ?, 'name', 'Обладнання 971001', 'ok', true,
                        'note', 'Виправлено'))
                    WHERE room_id = ? AND kind = 'weekly'
                    """, ITEM_WITH_FAULT, ROOM_WITH_FAULT);
            assertThat(preview(admin, CHECK_DAY).faults()).isEmpty();
            assertThat(sendStatus(admin, CHECK_DAY, RECIPIENT, fault)).isEqualTo(409);
            assertThat(sendStatus(admin, CHECK_DAY, RECIPIENT,
                    new Letter(fault.subject(), fault.body() + " "))).isEqualTo(409);
            assertThat(sent).isEmpty();
            assertThat(auditCount()).isEqualTo(auditBefore);
        } finally {
            resetData();
        }
    }

    @Test
    void transportFailureIsAuditedAndScheduleChangesNeverSend() {
        assumeEnabled();
        String admin = getAdminToken();
        resetData();
        try {
            Preview preview = preview(admin, CHECK_DAY);
            int failuresBefore = auditFailureCount("MAIL_DELIVERY_FAILED");
            doThrow(new MailSendException("smtp down"))
                    .when(mailSender).send(any(MimeMessagePreparator.class));

            assertThat(sendStatus(admin, CHECK_DAY, RECIPIENT, preview.faults().get(0)))
                    .isEqualTo(502);
            assertThat(sent).isEmpty();
            assertThat(auditFailureCount("MAIL_DELIVERY_FAILED"))
                    .isEqualTo(failuresBefore + 1);

            // A saved schedule or a fresh read never creates or sends a letter.
            prepareMailTransport();
            assertThat(scheduleUpdateStatus(admin, "10:15")).isEqualTo(200);
            assertThat(preview(admin, CHECK_DAY).faults()).hasSize(1);
            assertThat(sent).isEmpty();
        } finally {
            resetData();
        }
    }

    private void assertLetter(MimeMessage message, Letter letter) throws Exception {
        assertThat(message.getAllRecipients()).hasSize(1);
        assertThat(message.getAllRecipients()[0]).isInstanceOf(InternetAddress.class);
        InternetAddress to = (InternetAddress) message.getAllRecipients()[0];
        assertThat(to.getAddress()).isEqualTo(RECIPIENT);
        assertThat(message.getRecipients(Message.RecipientType.CC)).isNull();
        assertThat(message.getRecipients(Message.RecipientType.BCC)).isNull();
        assertThat(message.getSubject()).isEqualTo("[Тест] " + letter.subject());
        assertThat(message.getContent()).isEqualTo(letter.body());
        assertThat(message.getFrom()).hasSize(1);
        InternetAddress from = (InternetAddress) message.getFrom()[0];
        assertThat(from.getAddress()).isEqualTo("equipment@example.org");
        assertThat(from.getPersonal()).isEqualTo("Superhumans · Обладнання");
    }
}