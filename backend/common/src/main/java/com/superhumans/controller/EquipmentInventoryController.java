package com.superhumans.controller;

import com.superhumans.equipment.EquipmentEnabledCondition;
import com.superhumans.equipment.EquipmentInventoryService;
import com.superhumans.equipment.EquipmentInventoryService.ChangeRequest;
import com.superhumans.equipment.EquipmentInventoryService.InventoryRow;
import com.superhumans.equipment.EquipmentInventoryService.MovementView;
import com.superhumans.equipment.EquipmentInventoryService.RetirementRequest;
import com.superhumans.equipment.EquipmentInventoryService.RetirementView;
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
 * Thin adapter for the room inventory and movement history. Everything needs
 * EQUIPMENT_MANAGE (or ADMINISTRATOR); the service owns locks, idempotency,
 * returns and the same-transaction audit fact.
 */
@RestController
@RequestMapping("/api/equipment-checks/inventory")
@Conditional(EquipmentEnabledCondition.class)
@PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_MANAGE')")
public class EquipmentInventoryController {

    private final EquipmentInventoryService service;

    public EquipmentInventoryController(EquipmentInventoryService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_MANAGE')")
    public List<InventoryRow> inventory() {
        return service.inventory();
    }

    @GetMapping("/movements")
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_MANAGE')")
    public List<MovementView> movements() {
        return service.movements();
    }

    @GetMapping("/retirements")
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_MANAGE')")
    public List<RetirementView> retirements() {
        return service.retirements();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_MANAGE')")
    public ResponseEntity<Void> change(@RequestBody ChangeRequest request,
                                       Authentication authentication) {
        Long actorId = AuthUsers.idOrNull(authentication);
        if (actorId == null) {
            throw new BadRequestException("Не визначено виконавця зміни");
        }
        service.change(request, actorId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/retirements")
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_MANAGE')")
    public ResponseEntity<Void> retire(@RequestBody RetirementRequest request,
                                       Authentication authentication) {
        Long actorId = AuthUsers.idOrNull(authentication);
        if (actorId == null) {
            throw new BadRequestException("Не визначено виконавця виведення");
        }
        service.retire(request, actorId);
        return ResponseEntity.noContent().build();
    }
}