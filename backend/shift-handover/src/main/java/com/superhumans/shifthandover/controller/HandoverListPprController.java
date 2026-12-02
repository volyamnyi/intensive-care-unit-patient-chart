package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverListPprService;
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

/** Explicit list-scoped PPR; ICU episodes are not a handover source. */
@RestController
@RequestMapping("/api/handovers/ppr/lists")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverListPprController {
    private final HandoverListPprService service;
    private final HandoverUserContext users;

    public HandoverListPprController(HandoverListPprService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping("/{listId}/history")
    public List<HandoverListPprService.Event> history(Authentication auth, @PathVariable UUID listId,
            @RequestParam UUID departmentId) {
        return service.history(users.actor(auth), departmentId, listId);
    }

    @PutMapping("/{listId}")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverListPprService.Event change(Authentication auth, @PathVariable UUID listId,
            @RequestBody HandoverListPprService.Change input) {
        throw new com.superhumans.shifthandover.service.HandoverFailure(410, "ENDPOINT_REMOVED",
                "Редагування ППР за листком вимкнено. Керуйте ППР у реєстрі пацієнтів лікаря.");
    }
}