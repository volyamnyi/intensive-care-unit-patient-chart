package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverClinicalService;
import com.superhumans.shifthandover.service.HandoverService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/handovers")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverClinicalController {
    private final HandoverClinicalService service;
    private final HandoverUserContext users;

    public HandoverClinicalController(HandoverClinicalService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @PutMapping("/{id}/draft/patients")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT')")
    public HandoverService.Result card(Authentication auth, @PathVariable UUID id,
            @RequestBody HandoverClinicalService.CardInput input) {
        return service.putCard(users.actor(auth), id, input);
    }

    @GetMapping("/{id}/revisions/{revision}/patients")
    public List<HandoverClinicalService.Card> cards(Authentication auth, @PathVariable UUID id, @PathVariable int revision) {
        return service.cards(users.actor(auth), id, revision);
    }

    @PostMapping("/{id}/source/manual")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT')")
    public HandoverService.Result attest(Authentication auth, @PathVariable UUID id,
            @RequestBody HandoverClinicalService.Attest input) {
        return service.attest(users.actor(auth), id, input);
    }

    @GetMapping("/{id}/revisions/{revision}/source")
    public HandoverClinicalService.Source source(Authentication auth, @PathVariable UUID id, @PathVariable int revision) {
        return service.source(users.actor(auth), id, revision);
    }

    @PostMapping("/{id}/source/acknowledge")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverService.Result acknowledge(Authentication auth, @PathVariable UUID id,
            @RequestBody HandoverClinicalService.Mutation input) {
        return service.acknowledge(users.actor(auth), id, input);
    }

    @PutMapping("/{id}/reviews/{snapshot}")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverService.Result review(Authentication auth, @PathVariable UUID id, @PathVariable UUID snapshot,
            @RequestBody HandoverClinicalService.Mutation input) {
        return service.review(users.actor(auth), id, snapshot, input, true);
    }

    @DeleteMapping("/{id}/reviews/{snapshot}")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverService.Result unreview(Authentication auth, @PathVariable UUID id, @PathVariable UUID snapshot,
            @RequestBody HandoverClinicalService.Mutation input) {
        return service.review(users.actor(auth), id, snapshot, input, false);
    }
}
