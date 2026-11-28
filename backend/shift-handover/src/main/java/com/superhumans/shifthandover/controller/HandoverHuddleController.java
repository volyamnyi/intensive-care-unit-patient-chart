package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverStatisticsService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Nurse-facing huddle read/report channel; no clinical handover mutation is exposed here. */
@RestController
@RequestMapping("/api/handovers/huddle")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR','NURSE')")
public class HandoverHuddleController {
    private final HandoverStatisticsService service;
    private final HandoverUserContext users;

    public HandoverHuddleController(HandoverStatisticsService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping("/current")
    public HandoverStatisticsService.CurrentHuddle current(Authentication auth, @RequestParam UUID departmentId) {
        return service.current(users.actor(auth), departmentId);
    }

    @GetMapping("/{handoverId}")
    public HandoverStatisticsService.Summary summary(Authentication auth, @PathVariable UUID handoverId) {
        return service.summary(users.actor(auth), handoverId);
    }

    @PostMapping("/{handoverId}/attestations")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR','NURSE')")
    public HandoverStatisticsService.AttestationView attest(Authentication auth, @PathVariable UUID handoverId,
            @RequestBody HandoverStatisticsService.Attestation request) {
        return service.attest(users.actor(auth), handoverId, request);
    }
}