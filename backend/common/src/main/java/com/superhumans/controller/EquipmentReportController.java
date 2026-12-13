package com.superhumans.controller;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.equipment.EquipmentAuditActions;
import com.superhumans.equipment.EquipmentEnabledCondition;
import com.superhumans.equipment.EquipmentReportService;
import com.superhumans.equipment.EquipmentReportService.ReportView;
import com.superhumans.equipment.EquipmentReportService.TimelineView;
import java.time.LocalDate;
import java.util.List;
import org.springframework.context.annotation.Conditional;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only manager report: current state, period faults and weekly plan
 * fulfilment. Both endpoints emit one recommended Audit v2 view fact; the
 * service performs one report query and one timeline query per opening.
 */
@RestController
@RequestMapping("/api/equipment-checks/report")
@Conditional(EquipmentEnabledCondition.class)
public class EquipmentReportController {

    private final EquipmentReportService service;
    private final DomainAuditEmitter auditEmitter;

    public EquipmentReportController(EquipmentReportService service,
                                     DomainAuditEmitter auditEmitter) {
        this.service = service;
        this.auditEmitter = auditEmitter;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_HISTORY')")
    public ReportView report(@RequestParam(required = false) LocalDate from,
                             @RequestParam(required = false) LocalDate to) {
        ReportView view = service.report(from, to);
        auditEmitter.emit("platform", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.USER_ACTIVITY)
                .module("platform")
                .functionalArea("equipment")
                .action(EquipmentAuditActions.REPORT_VIEW)
                .actionType(ActionType.VIEW)
                .target(new AuditEvent.AuditTarget(
                        "EquipmentReport", from + ".." + to, null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .affectedRecords(view.items().size())
                .source(AuditEvent.AuditSource.API)
                .build());
        return view;
    }

    @GetMapping("/{item}/timeline")
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_HISTORY')")
    public List<TimelineView> timeline(@PathVariable int item) {
        List<TimelineView> entries = service.timeline(item);
        auditEmitter.emit("platform", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.USER_ACTIVITY)
                .module("platform")
                .functionalArea("equipment")
                .action(EquipmentAuditActions.REPORT_VIEW)
                .actionType(ActionType.VIEW)
                .target(new AuditEvent.AuditTarget(
                        "EquipmentItem", Integer.toString(item), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .affectedRecords(entries.size())
                .source(AuditEvent.AuditSource.API)
                .build());
        return entries;
    }
}