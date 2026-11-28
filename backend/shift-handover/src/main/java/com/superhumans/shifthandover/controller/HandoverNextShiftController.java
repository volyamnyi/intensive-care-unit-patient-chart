package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverNextShiftService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/handovers/{id}/next-shift")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverNextShiftController {
    private final HandoverNextShiftService service;
    private final HandoverUserContext users;

    public HandoverNextShiftController(HandoverNextShiftService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverNextShiftService.NextShiftView create(Authentication auth, @PathVariable UUID id,
            @RequestBody HandoverNextShiftService.NextShiftRequest input) {
        if (input == null) {
            throw new com.superhumans.shifthandover.service.HandoverFailure(400, "VALIDATION_ERROR",
                    "Потрібні параметри наступної зміни.");
        }
        users.requireDoctor(input.outgoingDoctorId());
        users.requireDoctor(input.incomingDoctorId());
        return service.createNext(users.actor(auth), id, input);
    }
}
