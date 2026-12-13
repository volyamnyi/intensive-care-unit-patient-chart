package com.superhumans.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * #537: the module must start and stay usable without mail settings. This
 * context deliberately has no sender address, so the preview still works while
 * the confirmed test send answers 503 before resolving any transport.
 */
@TestPropertySource(properties = {
        "spring.mail.username=",
        "management.health.mail.enabled=false"
})
class EquipmentNotificationMailConfigIntegrationTest
        extends AbstractEquipmentNotificationIntegrationTest {

    @Test
    void startsWithoutMailSettingsAndKeepsPreviewWorking() {
        assumeEnabled();
        String admin = getAdminToken();
        resetData();
        try {
            Preview preview = preview(admin, CHECK_DAY);
            assertThat(preview.faults()).hasSize(1);
            int failuresBefore = auditFailureCount("MAIL_NOT_CONFIGURED");

            assertThat(sendStatus(admin, CHECK_DAY, RECIPIENT, preview.faults().get(0)))
                    .isEqualTo(503);
            assertThat(sent).isEmpty();
            assertThat(auditFailureCount("MAIL_NOT_CONFIGURED"))
                    .isEqualTo(failuresBefore + 1);
        } finally {
            resetData();
        }
    }
}