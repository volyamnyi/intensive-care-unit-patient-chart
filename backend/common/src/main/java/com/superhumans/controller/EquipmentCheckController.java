package com.superhumans.controller;

import com.superhumans.equipment.EquipmentCheckService;
import com.superhumans.equipment.EquipmentCheckService.CatalogItem;
import com.superhumans.equipment.EquipmentCheckService.Submission;
import com.superhumans.equipment.EquipmentEnabledCondition;
import com.superhumans.exception.BadRequestException;
import com.superhumans.util.AuthUsers;
import java.util.List;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin adapter for the catalogue and immutable equipment checklist snapshot.
 * ADMINISTRATOR or EQUIPMENT_CHECK/HISTORY may use it; MANAGE/CORRECT alone do
 * not. The service owns validation, snapshot, transaction and Audit v2.
 */
@RestController
@RequestMapping("/api/equipment-checks")
@Conditional(EquipmentEnabledCondition.class)
public class EquipmentCheckController {

    private final EquipmentCheckService service;

    public EquipmentCheckController(EquipmentCheckService service) {
        this.service = service;
    }

    @GetMapping("/catalog")
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.hasAny('EQUIPMENT_CHECK','EQUIPMENT_HISTORY')")
    public List<CatalogItem> catalog() {
        return service.catalog();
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