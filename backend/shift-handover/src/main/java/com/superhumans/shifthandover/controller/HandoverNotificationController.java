package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverNotificationService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/handovers/{id}/notifications")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverNotificationController {
    private final HandoverNotificationService service;
    private final HandoverUserContext users;

    public HandoverNotificationController(HandoverNotificationService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping
    public List<HandoverNotificationService.Notification> list(Authentication auth, @PathVariable UUID id) {
        return service.list(users.actor(auth), id);
    }

    @PostMapping("/{eventId}/retry")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public void retry(Authentication auth, @PathVariable UUID id, @PathVariable UUID eventId) {
        service.retry(users.actor(auth), id, eventId);
    }

}
