package com.superhumans.controller;

import com.superhumans.equipment.EquipmentCorrectionService;
import com.superhumans.equipment.EquipmentCorrectionService.CorrectionRequest;
import com.superhumans.equipment.EquipmentCorrectionService.CorrectionRow;
import com.superhumans.equipment.EquipmentEnabledCondition;
import com.superhumans.exception.BadRequestException;
import com.superhumans.util.AuthUsers;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin adapter for the correction history and the append-only correction
 * command. HISTORY alone can read; CORRECT together with HISTORY (or
 * ADMINISTRATOR) can write. The service owns the row lock, idempotency,
 * revision check and the same-transaction audit fact.
 */
@RestController
@RequestMapping("/api/equipment-checks/{checkId}/corrections")
@Conditional(EquipmentEnabledCondition.class)
public class EquipmentCorrectionController {

    private final EquipmentCorrectionService service;

    public EquipmentCorrectionController(EquipmentCorrectionService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_HISTORY')")
    public List<CorrectionRow> history(@PathVariable UUID checkId) {
        return service.history(checkId);
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMINISTRATOR') or (@permissionService.has('EQUIPMENT_CORRECT') and @permissionService.has('EQUIPMENT_HISTORY'))")
    public ResponseEntity<Void> correct(@PathVariable UUID checkId,
                                        @RequestBody CorrectionRequest request,
                                        Authentication authentication) {
        Long actorId = AuthUsers.idOrNull(authentication);
        if (actorId == null) {
            throw new BadRequestException("Не визначено виконавця виправлення");
        }
        service.correct(checkId, request, actorId);
        return ResponseEntity.noContent().build();
    }
}