package com.superhumans.equipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.superhumans.audit.AuditActionCatalog;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.equipment.EquipmentNotificationService.Letter;
import com.superhumans.equipment.EquipmentNotificationService.Preview;
import com.superhumans.exception.BadRequestException;
import com.superhumans.exception.VersionConflictException;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * #537/#538: the server-side re-match before a manual test send. Covers all
 * validation, stale/fault/missed matching and the three audit outcomes without
 * a transport.
 */
@ExtendWith(MockitoExtension.class)
class EquipmentNotificationTestServiceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 6);
    private static final Letter FAULT = new Letter("Fault", "fault body");
    private static final Letter MISSED = new Letter("Missed", "missed body");

    @Mock
    private EquipmentNotificationService previewService;
    @Mock
    private EquipmentNotificationMailService mailService;
    @Mock
    private DomainAuditEmitter auditEmitter;

    private EquipmentNotificationTestService service;
    private Preview preview;

    @BeforeEach
    void setUp() {
        service = new EquipmentNotificationTestService(previewService, mailService, auditEmitter);
        preview = new Preview(DAY, "06.12.2026 10:00", DAY,
                "fault@example.org", "missed@example.org", List.of(FAULT), MISSED, true);
        lenient().when(previewService.preview(DAY)).thenReturn(preview);
    }

    @Test
    void rejectsEveryIncompleteRequestBeforeLookingAtThePreview() {
        assertThatThrownBy(() -> service.send(null, "r@example.org", FAULT, 1L))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.send(DAY, "r@example.org", null, 1L))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.send(DAY, "r@example.org",
                new Letter(null, "body"), 1L)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.send(DAY, "r@example.org",
                new Letter("subject", null), 1L)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.send(DAY, "r@example.org", FAULT, null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.send(DAY, "r@example.org", FAULT, 0L))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(previewService, mailService, auditEmitter);
    }

    @Test
    void rejectsAnAddressShapeBeforeLookingAtThePreview() {
        assertThatThrownBy(() -> service.send(DAY, "one@example.org, two@example.org",
                FAULT, 1L)).isInstanceOf(BadRequestException.class);
        verifyNoInteractions(previewService, mailService, auditEmitter);
    }

    @Test
    void rejectsALetterThatNoLongerMatchesTheCurrentPreview() {
        assertThatThrownBy(() -> service.send(DAY, "r@example.org",
                new Letter("Old", "old body"), 1L))
                .isInstanceOf(VersionConflictException.class);
        assertThatThrownBy(() -> service.send(DAY, "r@example.org",
                new Letter("Other", "other body"), 1L))
                .isInstanceOf(VersionConflictException.class);
        verifyNoInteractions(mailService, auditEmitter);
    }

    @Test
    void matchesTheCurrentMissedLetter() {
        Preview withoutFaults = new Preview(DAY, "06.12.2026 10:00", DAY,
                "", "", List.of(), MISSED, true);
        when(previewService.preview(DAY)).thenReturn(withoutFaults);

        service.send(DAY, "r@example.org", MISSED, 7L);

        verify(mailService).send(MISSED, "r@example.org");
        AuditEvent event = capturedEvent();
        assertThat(event.outcome()).isEqualTo(AuditEvent.AuditOutcome.SUCCESS);
        assertThat(event.action()).isEqualTo(EquipmentAuditActions.NOTIFICATION_TEST);
        assertThat(event.target().entityId()).isEqualTo("2026-12-06");
        assertThat(event.affectedRecords()).isEqualTo(1);
        assertThat(event.errorCode()).isNull();
    }

    @Test
    void matchesTheCurrentFaultWhenThereIsNoMissedLetter() {
        Preview withoutMissed = new Preview(DAY, "06.12.2026 10:00", DAY,
                "", "", List.of(FAULT), null, true);
        when(previewService.preview(DAY)).thenReturn(withoutMissed);

        service.send(DAY, "r@example.org", FAULT, 7L);

        verify(mailService).send(FAULT, "r@example.org");
        assertThat(capturedEvent().outcome()).isEqualTo(AuditEvent.AuditOutcome.SUCCESS);
    }

    @Test
    void rejectsAnUnknownLetterWhenThereIsNoMissedLetter() {
        Preview withoutMissed = new Preview(DAY, "06.12.2026 10:00", DAY,
                "", "", List.of(FAULT), null, true);
        when(previewService.preview(DAY)).thenReturn(withoutMissed);

        assertThatThrownBy(() -> service.send(DAY, "r@example.org",
                new Letter("Other", "other"), 7L))
                .isInstanceOf(VersionConflictException.class);
        verifyNoInteractions(mailService, auditEmitter);
    }

    @Test
    void auditsAMissingSenderAndRethrows() {
        doThrow(new MailNotConfiguredException()).when(mailService).send(FAULT, "r@example.org");

        assertThatThrownBy(() -> service.send(DAY, "r@example.org", FAULT, 7L))
                .isInstanceOf(MailNotConfiguredException.class);

        AuditEvent event = capturedEvent();
        assertThat(event.outcome()).isEqualTo(AuditEvent.AuditOutcome.FAILURE);
        assertThat(event.errorCode()).isEqualTo("MAIL_NOT_CONFIGURED");
        assertThat(event.affectedRecords()).isZero();
    }

    @Test
    void auditsATransportFailureAndRethrows() {
        doThrow(new MailDeliveryException(new IllegalStateException("smtp")))
                .when(mailService).send(FAULT, "r@example.org");

        assertThatThrownBy(() -> service.send(DAY, "r@example.org", FAULT, 7L))
                .isInstanceOf(MailDeliveryException.class);

        AuditEvent event = capturedEvent();
        assertThat(event.outcome()).isEqualTo(AuditEvent.AuditOutcome.FAILURE);
        assertThat(event.errorCode()).isEqualTo("MAIL_DELIVERY_FAILED");
        assertThat(event.affectedRecords()).isZero();
    }

    @Test
    void doesNotAuditAValidationOrStaleFailure() {
        assertThatThrownBy(() -> service.send(DAY, "r@example.org",
                new Letter("Old", "old"), 7L))
                .isInstanceOf(VersionConflictException.class);
        verify(auditEmitter, never()).emit(any(), any());
    }

    @SuppressWarnings("unchecked")
    private AuditEvent capturedEvent() {
        ArgumentCaptor<Supplier<AuditEvent>> captor = ArgumentCaptor.forClass(Supplier.class);
        verify(auditEmitter).emit(eq("platform"), captor.capture());
        // Initialize the shared index with the actual build before simulating an enabled catalog.
        AuditActionCatalog.byCode();
        try (var provenance = mockStatic(EquipmentProvenance.class)) {
            provenance.when(EquipmentProvenance::current).thenReturn(
                    new EquipmentProvenance.Decision(true, EquipmentProvenance.BRANCH_REF, "a".repeat(40), "OK"));
            var definition = AuditActionCatalog.definitions().stream()
                    .filter(action -> EquipmentAuditActions.NOTIFICATION_TEST.equals(action.code()))
                    .findFirst().orElseThrow();
            try (var catalog = mockStatic(AuditActionCatalog.class)) {
                catalog.when(() -> AuditActionCatalog.require(EquipmentAuditActions.NOTIFICATION_TEST))
                        .thenReturn(definition);
                return captor.getValue().get();
            }
        }
    }
}
