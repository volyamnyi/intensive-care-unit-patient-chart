package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverStatisticsService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Meeting-summary metrics with per-metric provenance; unavailable data is never rendered as zero. */
@RestController
@RequestMapping("/api/handovers/{id}/statistics")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR','NURSE')")
public class HandoverStatisticsController {
    private final HandoverStatisticsService service;
    private final HandoverUserContext users;

    public HandoverStatisticsController(HandoverStatisticsService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping
    public HandoverStatisticsService.Summary summary(Authentication auth, @PathVariable UUID id) {
        return service.summary(users.actor(auth), id);
    }

    @PostMapping("/attestations")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR','NURSE')")
    public HandoverStatisticsService.AttestationView attest(Authentication auth, @PathVariable UUID id,
            @RequestBody HandoverStatisticsService.Attestation request) {
        return service.attest(users.actor(auth), id, request);
    }
}