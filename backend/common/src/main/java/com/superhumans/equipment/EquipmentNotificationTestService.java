package com.superhumans.equipment;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.exception.BadRequestException;
import com.superhumans.exception.VersionConflictException;
import java.time.LocalDate;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * One manual test send after a fresh preview match. The client letter is never
 * trusted: the selected day is recalculated and the exact subject/body must be
 * one of the current server letters. Mail is sent through the optional mail
 * service after validation; the audit fact contains the day and outcome only,
 * never the address or text.
 */
@Service
public class EquipmentNotificationTestService {

    private final EquipmentNotificationService previewService;
    private final EquipmentNotificationMailService mailService;
    private final DomainAuditEmitter auditEmitter;

    public EquipmentNotificationTestService(EquipmentNotificationService previewService,
                                            EquipmentNotificationMailService mailService,
                                            DomainAuditEmitter auditEmitter) {
        this.previewService = previewService;
        this.mailService = mailService;
        this.auditEmitter = auditEmitter;
    }

    public void send(LocalDate day, String recipient,
                     EquipmentNotificationService.Letter letter, Long actorId) {
        if (day == null || letter == null || letter.subject() == null || letter.body() == null
                || actorId == null || actorId <= 0) {
            throw new BadRequestException("Некоректні дані тестового листа");
        }
        String email = EquipmentNotificationMailService.recipient(recipient);
        EquipmentNotificationService.Preview preview = previewService.preview(day);
        boolean known = preview.faults().stream().anyMatch(letter::equals)
                || (preview.missed() != null && preview.missed().equals(letter));
        if (!known) {
            throw new VersionConflictException(
                    "Лист уже не актуальний. Оновіть перегляд і підтвердьте надсилання знову");
        }
        try {
            mailService.send(letter, email);
        } catch (MailNotConfiguredException failure) {
            audit(day, actorId, AuditEvent.AuditOutcome.FAILURE, "MAIL_NOT_CONFIGURED");
            throw failure;
        } catch (MailDeliveryException failure) {
            audit(day, actorId, AuditEvent.AuditOutcome.FAILURE, "MAIL_DELIVERY_FAILED");
            throw failure;
        }
        audit(day, actorId, AuditEvent.AuditOutcome.SUCCESS, null);
    }

    private void audit(LocalDate day, long actorId, AuditEvent.AuditOutcome outcome,
                       String errorCode) {
        auditEmitter.emit("platform", () -> AuditEvent.builder()
                .actor(new AuditEvent.AuditActor(
                        AuditEvent.ActorType.USER, Long.toString(actorId), null, null,
                        Set.of(), null, null))
                .eventClass(EventClass.BUSINESS)
                .module("platform")
                .functionalArea("equipment")
                .action(EquipmentAuditActions.NOTIFICATION_TEST)
                .actionType(ActionType.DELIVERY)
                .target(new AuditEvent.AuditTarget(
                        "EquipmentNotifications", day.toString(), null))
                .outcome(outcome)
                .errorCode(errorCode)
                .affectedRecords(outcome == AuditEvent.AuditOutcome.SUCCESS ? 1 : 0)
                .source(AuditEvent.AuditSource.API)
                .build());
    }
}