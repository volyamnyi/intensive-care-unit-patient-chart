package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverSourceChangeService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Known material source changes recorded against an exact handover revision. */
@RestController
@RequestMapping("/api/handovers/{id}/source-changes")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverSourceChangeController {
    private final HandoverSourceChangeService service;
    private final HandoverUserContext users;

    public HandoverSourceChangeController(HandoverSourceChangeService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping
    public List<HandoverSourceChangeService.Change> list(Authentication auth, @PathVariable UUID id,
            @RequestParam(required = false) Integer revision) {
        return revision == null ? service.list(users.actor(auth), id) : service.list(users.actor(auth), id, revision);
    }

    @PostMapping("/{changeId}/resolve")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public com.superhumans.shifthandover.service.HandoverService.Result resolve(Authentication auth,
            @PathVariable UUID id, @PathVariable UUID changeId,
            @RequestBody HandoverSourceChangeService.Resolve request) {
        return service.resolve(users.actor(auth), id, changeId, request);
    }
}
