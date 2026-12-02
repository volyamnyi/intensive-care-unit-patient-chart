package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverPatientPprService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Patient-scoped PPR: one batch read, explicit history and one atomic command. */
@RestController
@RequestMapping("/api/handovers/departments/{departmentId}/ppr")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverPatientPprController {
    private final HandoverPatientPprService service;
    private final HandoverUserContext users;

    public record ChangeInput(String action, String comment, int expectedVersion, UUID requestKey) {}

    public HandoverPatientPprController(HandoverPatientPprService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping
    public HandoverPatientPprService.Roster roster(Authentication authentication,
            @PathVariable UUID departmentId, @RequestParam List<Long> patientIds) {
        return service.roster(users.actor(authentication), departmentId, patientIds);
    }

    @GetMapping("/{patientId}/history")
    public List<HandoverPatientPprService.Event> history(Authentication authentication,
            @PathVariable UUID departmentId, @PathVariable long patientId) {
        return service.history(users.actor(authentication), departmentId, patientId);
    }

    @PutMapping("/{patientId}")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverPatientPprService.State change(Authentication authentication,
            @PathVariable UUID departmentId, @PathVariable long patientId, @RequestBody ChangeInput input) {
        return service.change(users.actor(authentication), departmentId, patientId,
                input == null ? null : new HandoverPatientPprService.Change(
                        input.action(), input.comment(), input.expectedVersion(), input.requestKey()));
    }
}