package com.superhumans.controller;

import com.superhumans.equipment.EquipmentEnabledCondition;
import com.superhumans.equipment.EquipmentErrorCodes;
import com.superhumans.equipment.EquipmentRecipientsService;
import com.superhumans.equipment.EquipmentRecipientsService.InvalidFieldException;
import com.superhumans.equipment.EquipmentRecipientsService.Recipients;
import com.superhumans.exception.BadRequestException;
import com.superhumans.util.AuthUsers;
import java.util.Map;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Manager-only recipient lists. The stable field code lets the UI mark the
 * offending textarea; a stale recipients revision is a normal 409. The audit
 * fact contains no addresses.
 */
@RestController
@RequestMapping("/api/equipment-checks/schedule/recipients")
@Conditional(EquipmentEnabledCondition.class)
public class EquipmentRecipientsController {

    private final EquipmentRecipientsService service;

    public EquipmentRecipientsController(EquipmentRecipientsService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_MANAGE')")
    public Recipients read() {
        return service.read();
    }

    @PutMapping
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_MANAGE')")
    public Recipients update(@RequestBody Recipients input, Authentication authentication) {
        Long actorId = AuthUsers.idOrNull(authentication);
        if (actorId == null) {
            throw new BadRequestException("Не визначено виконавця зміни отримувачів");
        }
        return service.update(input, actorId);
    }

    @ExceptionHandler(InvalidFieldException.class)
    public ResponseEntity<Map<String, String>> invalidField(InvalidFieldException failure) {
        return ResponseEntity.badRequest().body(Map.of(
                "code", EquipmentErrorCodes.RECIPIENTS_INVALID,
                "field", failure.field()));
    }
}