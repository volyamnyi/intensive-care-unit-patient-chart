package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverPprService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/handovers/ppr")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverPprController {
    private final HandoverPprService service;
    private final HandoverUserContext users;

    public HandoverPprController(HandoverPprService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @PutMapping("/{episodeId}")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT')")
    public HandoverPprService.Event change(Authentication auth, @PathVariable UUID episodeId,
            @RequestBody HandoverPprService.Change input) {
        return service.change(users.actor(auth), episodeId, input);
    }

    @GetMapping("/{episodeId}/history")
    public List<HandoverPprService.Event> history(Authentication auth, @PathVariable UUID episodeId,
            @RequestParam UUID departmentId) {
        return service.history(users.actor(auth), departmentId, episodeId);
    }
}
