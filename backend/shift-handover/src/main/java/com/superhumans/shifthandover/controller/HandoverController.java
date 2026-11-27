package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverUserContext;
import com.superhumans.shifthandover.service.HandoverService;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Actors are resolved from the active server session, never supplied in request JSON. */
@RestController
@RequestMapping("/api/handovers")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverController {
    private final HandoverService service;
    private final HandoverUserContext users;

    public HandoverController(HandoverService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    public record Create(UUID departmentId, LocalDate incomingDate, long outgoingDoctorId, long incomingDoctorId) {}

    @PostMapping
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverService.Result create(Authentication authentication, @RequestBody Create request) {
        var actor = users.actor(authentication);
        users.requireDoctor(request.outgoingDoctorId());
        users.requireDoctor(request.incomingDoctorId());
        return service.create(actor, request.departmentId(), request.incomingDate(),
                request.outgoingDoctorId(), request.incomingDoctorId());
    }

    @GetMapping("/{id}")
    public HandoverService.View get(Authentication authentication, @PathVariable UUID id) {
        return service.get(users.actor(authentication), id);
    }

    @GetMapping("/{id}/revisions/{revision}")
    public HandoverService.Revision revision(Authentication authentication, @PathVariable UUID id,
            @PathVariable int revision) {
        return service.revision(users.actor(authentication), id, revision);
    }

    @PatchMapping("/{id}/draft")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT')")
    public HandoverService.Result edit(Authentication authentication, @PathVariable UUID id,
            @RequestBody HandoverService.Command command) {
        return execute(authentication, id, command, "EDIT");
    }

    @PostMapping("/{id}/{operation:ready|submit|accept|return|withdraw}")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverService.Result transition(Authentication authentication, @PathVariable UUID id,
            @PathVariable String operation, @RequestBody HandoverService.Command command) {
        return execute(authentication, id, command, operation.toUpperCase(java.util.Locale.ROOT));
    }

    private HandoverService.Result execute(Authentication authentication, UUID id,
            HandoverService.Command command, String action) {
        return service.execute(users.actor(authentication), id, new HandoverService.Command(
                command.requestKey(), command.expectedVersion(), command.revision(), action,
                command.summary(), command.noIssues(), command.checklist(), command.administrative(), command.reason()));
    }

}
