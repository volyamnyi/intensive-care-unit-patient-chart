package com.superhumans.controller;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.equipment.EquipmentAuditActions;
import com.superhumans.equipment.EquipmentCheckService;
import com.superhumans.equipment.EquipmentCheckService.CatalogItem;
import com.superhumans.equipment.EquipmentCheckService.HistoryRow;
import com.superhumans.equipment.EquipmentCheckService.Submission;
import com.superhumans.equipment.EquipmentEnabledCondition;
import com.superhumans.exception.BadRequestException;
import com.superhumans.util.AuthUsers;
import java.time.LocalDate;
import java.util.List;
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
 * Thin adapter for the catalogue, immutable checklist snapshots and the
 * Kyiv-day journal. ADMINISTRATOR or EQUIPMENT_CHECK/HISTORY may fill checks;
 * the journal itself requires HISTORY. MANAGE/CORRECT alone do not open either.
 * The service owns validation, snapshot and transaction; Audit v2 is emitted at
 * this boundary.
 */
@RestController
@RequestMapping("/api/equipment-checks")
@Conditional(EquipmentEnabledCondition.class)
public class EquipmentCheckController {

    private final EquipmentCheckService service;
    private final DomainAuditEmitter auditEmitter;

    public EquipmentCheckController(EquipmentCheckService service, DomainAuditEmitter auditEmitter) {
        this.service = service;
        this.auditEmitter = auditEmitter;
    }

    @GetMapping("/catalog")
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.hasAny('EQUIPMENT_CHECK','EQUIPMENT_HISTORY')")
    public List<CatalogItem> catalog() {
        return service.catalog();
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_HISTORY')")
    public List<HistoryRow> history(@RequestParam(required = false) LocalDate from,
                                    @RequestParam(required = false) LocalDate to) {
        List<HistoryRow> rows = service.history(from, to);
        auditEmitter.emit("platform", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.USER_ACTIVITY)
                .module("platform")
                .functionalArea("equipment")
                .action(EquipmentAuditActions.CHECK_HISTORY)
                .actionType(ActionType.VIEW)
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .affectedRecords(rows.size())
                .source(AuditEvent.AuditSource.API)
                .build());
        return rows;
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.hasAny('EQUIPMENT_CHECK','EQUIPMENT_HISTORY')")
    public ResponseEntity<Void> create(@RequestBody Submission submission,
                                       Authentication authentication) {
        Long actorId = AuthUsers.idOrNull(authentication);
        if (actorId == null) {
            throw new BadRequestException("Не визначено виконавця перевірки");
        }
        service.create(submission, actorId);
        return ResponseEntity.noContent().build();
    }
}