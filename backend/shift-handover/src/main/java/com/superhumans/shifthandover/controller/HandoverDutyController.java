package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverDutyService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Personal duty confirmations: one side, one doctor, one explicit request. */
@RestController
@RequestMapping("/api/handovers/departments/{departmentId}/duty")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverDutyController {
    private final HandoverDutyService service;
    private final HandoverUserContext users;

    public record ConfirmInput(UUID requestKey, int expectedVersion) {}
    public record CorrectionInput(UUID requestKey, int expectedVersion, String reason) {}

    public HandoverDutyController(HandoverDutyService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @PostMapping("/{date}/{side}/confirmation")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverDutyService.Confirmation confirm(Authentication authentication,
            @PathVariable UUID departmentId,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @PathVariable String side, @RequestBody ConfirmInput input) {
        return service.confirm(users.actor(authentication), departmentId, date, side,
                input == null ? null : new HandoverDutyService.Confirm(input.requestKey(), input.expectedVersion()));
    }

    @PostMapping("/{date}/{side}/correction")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverDutyService.Confirmation correct(Authentication authentication,
            @PathVariable UUID departmentId,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @PathVariable String side, @RequestBody CorrectionInput input) {
        return service.correct(users.actor(authentication), departmentId, date, side,
                input == null ? null : new HandoverDutyService.Correction(
                        input.requestKey(), input.expectedVersion(), input.reason()));
    }
}