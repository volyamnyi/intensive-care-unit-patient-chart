package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverRecipientService;
import com.superhumans.shifthandover.service.HandoverService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/handovers/{id}")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverRecipientController {
    private final HandoverRecipientService service;
    private final HandoverUserContext users;

    public HandoverRecipientController(HandoverRecipientService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @PostMapping("/exceptions")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT')")
    public HandoverService.Result noShow(Authentication auth, @PathVariable UUID id,
            @RequestBody HandoverRecipientService.NoShow input) {
        return service.noShow(users.actor(auth), id, input);
    }

    @GetMapping("/exceptions")
    public HandoverRecipientService.ExceptionPage exceptions(Authentication auth, @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.exceptions(users.actor(auth), id, page, size);
    }

    @PostMapping("/recipient-assignments")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverService.Result assign(Authentication auth, @PathVariable UUID id,
            @RequestBody HandoverRecipientService.Assign input) {
        return service.assign(users.actor(auth), id, input);
    }

    @GetMapping("/recipient-assignments")
    public HandoverRecipientService.AssignmentPage assignments(Authentication auth, @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.assignments(users.actor(auth), id, page, size);
    }

    @GetMapping("/no-show/escalations")
    public java.util.List<HandoverRecipientService.EscalationView> escalations(Authentication auth,
            @PathVariable UUID id) {
        return service.escalations(users.actor(auth), id);
    }

    @PostMapping("/no-show/escalations/{escalationId}/acknowledge")
    @PreAuthorize("hasAnyRole('HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverRecipientService.EscalationView acknowledge(Authentication auth, @PathVariable UUID id,
            @PathVariable UUID escalationId) {
        return service.acknowledge(users.actor(auth), id, escalationId);
    }
}
