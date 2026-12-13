package com.superhumans.controller;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.equipment.EquipmentAuditActions;
import com.superhumans.equipment.EquipmentEnabledCondition;
import com.superhumans.equipment.EquipmentNotificationService;
import com.superhumans.equipment.EquipmentNotificationService.Preview;
import java.time.LocalDate;
import org.springframework.context.annotation.Conditional;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only notification preview. The service owns the schedule/fault/missed
 * calculation; the controller emits one recommended view fact. No mail sender
 * is injected here; manual test sending is a separate operation (#537).
 */
@RestController
@RequestMapping("/api/equipment-checks/schedule/notifications")
@Conditional(EquipmentEnabledCondition.class)
public class EquipmentNotificationPreviewController {

    private final EquipmentNotificationService service;
    private final DomainAuditEmitter auditEmitter;

    public EquipmentNotificationPreviewController(EquipmentNotificationService service,
                                                  DomainAuditEmitter auditEmitter) {
        this.service = service;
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
}