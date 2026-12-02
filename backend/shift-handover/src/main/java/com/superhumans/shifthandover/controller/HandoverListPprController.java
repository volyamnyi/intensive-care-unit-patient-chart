package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverFailure;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Legacy list-scoped PPR endpoint, retired after the patient-scoped cutover.
 * It stays as an explicit tombstone so old clients get an actionable 410 instead of 404.
 */
@RestController
@RequestMapping("/api/handovers/ppr/lists")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverListPprController {
    @GetMapping("/{listId}/history")
    public void history(@PathVariable UUID listId) {
        throw gone();
    }

    @PutMapping("/{listId}")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public void change(@PathVariable UUID listId) {
        throw gone();
    }

    private static HandoverFailure gone() {
        return new HandoverFailure(410, "ENDPOINT_REMOVED",
                "ППР за листком вимкнено: керуйте ППР пацієнта в реєстрі листків лікарських призначень.");
    }
}