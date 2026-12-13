package com.superhumans.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.equipment.EquipmentNotificationService;
import com.superhumans.equipment.EquipmentNotificationService.Letter;
import com.superhumans.equipment.EquipmentNotificationService.Preview;
import com.superhumans.equipment.EquipmentNotificationTestService;
import com.superhumans.exception.BadRequestException;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;

/** #537/#538: controller branches for preview and the confirmed test send. */
@ExtendWith(MockitoExtension.class)
class EquipmentNotificationPreviewControllerTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 6);
    private static final Letter LETTER = new Letter("Subject", "Body");

    @Mock
    private EquipmentNotificationService service;
    @Mock
    private EquipmentNotificationTestService testService;
    @Mock
    private DomainAuditEmitter auditEmitter;

    private EquipmentNotificationPreviewController controller;

    @BeforeEach
    void setUp() {
        controller = new EquipmentNotificationPreviewController(service, testService, auditEmitter);
    }

    @Test
    void previewReturnsTheServiceViewAndEmitsOneViewFact() {
        Preview preview = new Preview(DAY, "06.12.2026 10:00", DAY,
                "fault@example.org", "missed@example.org", List.of(LETTER), null, true);
        when(service.preview(null)).thenReturn(preview);

        assertThat(controller.preview(null)).isSameAs(preview);
        verify(auditEmitter).emit(eq("platform"), any());
    }

    @Test
    void sendRejectsAMissingActor() {
        Authentication authentication = mock(Authentication.class);
        when(authentication.getCredentials()).thenReturn(null);

        assertThatThrownBy(() -> controller.sendTest(
                new EquipmentNotificationPreviewController.TestRequest(DAY, "r@example.org", LETTER),
                authentication))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(testService);
    }

    @Test
    void sendPassesTheNullableRequestThroughToTheService() {
        Authentication authentication = mock(Authentication.class);
        when(authentication.getCredentials()).thenReturn(7L);

        var response = controller.sendTest(null, authentication);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(testService).send(null, null, null, 7L);
    }

    @Test
    void sendPassesTheRequestFieldsToTheService() {
        Authentication authentication = mock(Authentication.class);
        when(authentication.getCredentials()).thenReturn(9L);

        var response = controller.sendTest(
                new EquipmentNotificationPreviewController.TestRequest(DAY, "r@example.org", LETTER),
                authentication);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(testService).send(DAY, "r@example.org", LETTER, 9L);
    }
}