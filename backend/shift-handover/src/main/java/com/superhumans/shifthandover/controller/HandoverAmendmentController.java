package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverAmendmentService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/handovers/{id}/amendments")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverAmendmentController {
    private final HandoverAmendmentService service;
    private final HandoverUserContext users;

    public HandoverAmendmentController(HandoverAmendmentService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT')")
    public HandoverAmendmentService.Result create(Authentication auth, @PathVariable UUID id,
            @RequestBody HandoverAmendmentService.Create input) {
        return service.create(users.actor(auth), id, input);
    }

    @GetMapping
    public HandoverAmendmentService.Page list(Authentication auth, @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.list(users.actor(auth), id, page, size);
    }

    @GetMapping("/{amendment}")
    public HandoverAmendmentService.View get(Authentication auth, @PathVariable UUID id, @PathVariable UUID amendment) {
        return service.get(users.actor(auth), id, amendment);
    }

    @PatchMapping("/{amendment}")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT')")
    public HandoverAmendmentService.Result edit(Authentication auth, @PathVariable UUID id, @PathVariable UUID amendment,
            @RequestBody HandoverAmendmentService.Edit input) {
        return service.edit(users.actor(auth), id, amendment, input);
    }

    @PostMapping("/{amendment}/submit")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT')")
    public HandoverAmendmentService.Result submit(Authentication auth, @PathVariable UUID id, @PathVariable UUID amendment,
            @RequestBody HandoverAmendmentService.Action input) {
        return service.submit(users.actor(auth), id, amendment, input);
    }

    @PostMapping("/{amendment}/acknowledge")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT')")
    public HandoverAmendmentService.Result acknowledge(Authentication auth, @PathVariable UUID id, @PathVariable UUID amendment,
            @RequestBody HandoverAmendmentService.Action input) {
        return service.acknowledge(users.actor(auth), id, amendment, input);
    }

    @PostMapping("/{amendment}/recipient-assignments")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverAmendmentService.Result assign(Authentication auth, @PathVariable UUID id, @PathVariable UUID amendment,
            @RequestBody HandoverAmendmentService.Assign input) {
        return service.assign(users.actor(auth), id, amendment, input);
    }
}
