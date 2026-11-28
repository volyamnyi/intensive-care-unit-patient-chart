package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverSourceEventService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/handovers")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverSourceEventController {
    private final HandoverSourceEventService service;
    private final HandoverUserContext users;

    public HandoverSourceEventController(HandoverSourceEventService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @PostMapping("/source-events")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverSourceEventService.SourceEventView ingest(Authentication auth, @RequestBody HandoverSourceEventService.SourceEvent input) {
        return service.ingest(users.actor(auth), input);
    }

    @GetMapping("/{id}/source-events")
    public List<HandoverSourceEventService.SourceEventView> list(Authentication auth, @PathVariable UUID id) {
        return service.list(users.actor(auth), id);
    }
}
