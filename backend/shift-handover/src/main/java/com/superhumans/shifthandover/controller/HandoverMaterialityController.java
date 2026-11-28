package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverMaterialityService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Registers explicit clinical-owner decisions; the administrator does not approve clinical criteria themselves. */
@RestController
@RequestMapping("/api/handovers/materiality-rules")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverMaterialityController {
    private final HandoverMaterialityService service;
    private final HandoverUserContext users;

    public HandoverMaterialityController(HandoverMaterialityService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping
    public List<HandoverMaterialityService.Rule> list(Authentication auth, @RequestParam UUID departmentId) {
        return service.list(users.actor(auth), departmentId);
    }

    @PutMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public HandoverMaterialityService.Rule configure(Authentication auth,
            @RequestBody HandoverMaterialityService.Decision request) {
        return service.configure(users.administrator(auth), request);
    }
}
