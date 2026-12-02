package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverPprViewService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-only PPR projection of one handover revision (live or frozen at submission). */
@RestController
@RequestMapping("/api/handovers/{id}")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverPprReadController {
    private final HandoverPprViewService service;
    private final HandoverUserContext users;

    public HandoverPprReadController(HandoverPprViewService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping("/ppr")
    public HandoverPprViewService.View ppr(Authentication authentication, @PathVariable UUID id,
            @RequestParam(required = false) Integer revision) {
        return service.view(users.actor(authentication), id, revision);
    }
}