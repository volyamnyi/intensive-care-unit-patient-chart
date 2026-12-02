package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverCalendarService;
import com.superhumans.shifthandover.service.HandoverQueryService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/handovers")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverQueryController {
    private final HandoverQueryService service;
    private final HandoverCalendarService calendar;
    private final HandoverUserContext users;

    public HandoverQueryController(HandoverQueryService service, HandoverCalendarService calendar,
            HandoverUserContext users) {
        this.service = service;
        this.calendar = calendar;
        this.users = users;
    }

    /** Read-only date range; empty days are returned as unavailable cells and never created. */
    @GetMapping("/departments/{id}/calendar")
    public HandoverCalendarService.Calendar calendar(Authentication auth, @PathVariable UUID id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return calendar.calendar(users.actor(auth), id, from, to);
    }

    @GetMapping("/current")
    public Optional<HandoverQueryService.CurrentHandover> current(Authentication auth, @RequestParam UUID departmentId) {
        return service.current(users.actor(auth), departmentId);
    }

    /** Compact strip for the prescription list screen; empty when the caller has no handover scope. */
    @GetMapping("/by-prescription-list/{prescriptionListId}")
    public Optional<HandoverQueryService.PrescriptionListHandover> byPrescriptionList(Authentication auth,
            @PathVariable UUID prescriptionListId) {
        return service.forPrescriptionList(users.actor(auth), prescriptionListId);
    }

    @GetMapping("/operations")
    public HandoverQueryService.Operations operations(Authentication auth, @RequestParam UUID departmentId) {
        return service.operations(users.actor(auth), departmentId);
    }

    @GetMapping("/capabilities")
    public HandoverQueryService.Capabilities capabilities(Authentication auth, @RequestParam UUID departmentId) {
        return service.capabilities(users.actor(auth), departmentId);
    }

    @GetMapping
    public HandoverQueryService.ListPage list(Authentication auth, @RequestParam UUID departmentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long outgoingDoctorId,
            @RequestParam(required = false) Long incomingDoctorId,
            @RequestParam(required = false) Long patientId,
            @RequestParam(required = false) UUID prescriptionListId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.list(users.actor(auth), departmentId, from, to, status, outgoingDoctorId,
                incomingDoctorId, patientId, prescriptionListId, page, size);
    }

    @GetMapping("/{id}/history")
    public HandoverQueryService.HistoryPage history(Authentication auth, @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.history(users.actor(auth), id, page, size);
    }

    @GetMapping("/{id}/progress")
    public HandoverQueryService.Progress progress(Authentication auth, @PathVariable UUID id) {
        return service.progress(users.actor(auth), id);
    }

    @GetMapping("/{id}/acceptance-brief")
    public HandoverQueryService.AcceptanceBrief acceptanceBrief(Authentication auth, @PathVariable UUID id) {
        return service.acceptanceBrief(users.actor(auth), id);
    }
}
