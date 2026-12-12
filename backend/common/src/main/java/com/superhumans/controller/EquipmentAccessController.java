package com.superhumans.controller;

import com.superhumans.equipment.EquipmentAccessService;
import com.superhumans.equipment.EquipmentAccessService.Level;
import com.superhumans.equipment.EquipmentAccessService.Member;
import com.superhumans.equipment.EquipmentEnabledCondition;
import com.superhumans.exception.BadRequestException;
import com.superhumans.util.AuthUsers;
import java.util.List;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin admin adapter for personal equipment access. Registered only when the
 * exact-branch provenance gate is ON; every method is restricted to
 * ADMINISTRATOR. The service owns the transaction, history and Audit v2 fact.
 */
@RestController
@RequestMapping("/api/equipment-checks/access")
@Conditional(EquipmentEnabledCondition.class)
public class EquipmentAccessController {

    private final EquipmentAccessService service;

    public EquipmentAccessController(EquipmentAccessService service) {
        this.service = service;
    }

    public record Change(Level level, Integer revision) {
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public List<Member> users() {
        return service.list();
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<Void> assign(@PathVariable long id, @RequestBody Change change,
                                       Authentication authentication) {
        if (change == null || change.level() == null || change.revision() == null) {
            throw new BadRequestException("Некоректний рівень або ревізія доступу");
        }
        Long actorId = AuthUsers.idOrNull(authentication);
        service.change(id, change.level(), change.revision(), actorId);
        return ResponseEntity.noContent().build();
    }
}