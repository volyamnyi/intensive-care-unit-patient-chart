package com.superhumans.controller;

import com.superhumans.equipment.EquipmentEnabledCondition;
import com.superhumans.equipment.EquipmentScheduleService;
import com.superhumans.equipment.EquipmentScheduleService.ScheduleView;
import com.superhumans.equipment.EquipmentScheduleService.Settings;
import com.superhumans.exception.BadRequestException;
import com.superhumans.util.AuthUsers;
import org.springframework.context.annotation.Conditional;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Weekly schedule. Any equipment reader may view it; MANAGE or ADMINISTRATOR
 * may preview and save with the current schedule revision. The service owns the
 * Kyiv calculation, effective-day history and same-transaction audit.
 */
@RestController
@RequestMapping("/api/equipment-checks/schedule")
@Conditional(EquipmentEnabledCondition.class)
public class EquipmentScheduleController {

    private final EquipmentScheduleService service;

    public EquipmentScheduleController(EquipmentScheduleService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.hasAny('EQUIPMENT_CHECK','EQUIPMENT_HISTORY','EQUIPMENT_MANAGE')")
    public ScheduleView read() {
        return service.read();
    }

    @GetMapping("/preview")
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_MANAGE')")
    public ScheduleView preview(@RequestParam int checkDay, @RequestParam int reminderDay,
                                @RequestParam String time) {
        return service.preview(checkDay, reminderDay, time);
    }

    @PutMapping
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_MANAGE')")
    public ScheduleView update(@RequestBody Settings settings, Authentication authentication) {
        Long actorId = AuthUsers.idOrNull(authentication);
        if (actorId == null) {
            throw new BadRequestException("Не визначено виконавця зміни графіка");
        }
        return service.update(settings, actorId);
    }
}