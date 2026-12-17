package com.superhumans.controller;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.equipment.EquipmentAuditActions;
import com.superhumans.equipment.EquipmentEnabledCondition;
import com.superhumans.equipment.EquipmentNotificationService;
import com.superhumans.equipment.EquipmentNotificationService.Letter;
import com.superhumans.equipment.EquipmentNotificationService.Preview;
import com.superhumans.equipment.EquipmentNotificationTestService;
import com.superhumans.exception.BadRequestException;
import com.superhumans.util.AuthUsers;
import java.time.LocalDate;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Notification preview and the one confirmed manual test send. The preview
 * service owns the schedule/fault/missed calculation; the test service
 * recalculates it and refuses a stale client letter. The controller emits the
 * recommended view fact only; the send service audits its own outcome.
 */
@RestController
@RequestMapping("/api/equipment-checks/schedule/notifications")
@Conditional(EquipmentEnabledCondition.class)
public class EquipmentNotificationPreviewController {

    public record TestRequest(LocalDate day, String recipient, Letter letter) {
    }

    private final EquipmentNotificationService service;
    private final EquipmentNotificationTestService testService;
    private final DomainAuditEmitter auditEmitter;

    public EquipmentNotificationPreviewController(EquipmentNotificationService service,
                                                  EquipmentNotificationTestService testService,
                                                  DomainAuditEmitter auditEmitter) {
        this.service = service;
        this.testService = testService;
        this.auditEmitter = auditEmitter;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_MANAGE')")
    public Preview preview(@RequestParam(required = false) LocalDate day) {
        Preview preview = service.preview(day);
        auditEmitter.emit("platform", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.USER_ACTIVITY)
                .module("platform")
                .functionalArea("equipment")
                .action(EquipmentAuditActions.NOTIFICATION_PREVIEW)
                .actionType(ActionType.VIEW)
                .target(new AuditEvent.AuditTarget(
                        "EquipmentNotifications", preview.day().toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .affectedRecords(preview.faults().size() + (preview.missed() == null ? 0 : 1))
                .source(AuditEvent.AuditSource.API)
                .build());
        return preview;
    }

    /**
     * One explicitly confirmed manual test letter. A client-supplied subject or
     * body is only a reference: the service recalculates the preview for the
     * selected day and sends the exact server letter, or answers 409.
     */
    @PostMapping("/test")
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_MANAGE')")
    public ResponseEntity<Void> sendTest(@RequestBody(required = false) TestRequest request,
                                         Authentication authentication) {
        Long actorId = AuthUsers.idOrNull(authentication);
        if (actorId == null) {
            throw new BadRequestException("Не вдалося визначити поточного користувача");
        }
        testService.send(
                request == null ? null : request.day(),
                request == null ? null : request.recipient(),
                request == null ? null : request.letter(),
                actorId);
        return ResponseEntity.noContent().build();
    }
}