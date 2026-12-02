package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverAuthorityService;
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
import org.springframework.web.bind.annotation.RestController;

/** Explicit administrative grants; department/member administration was removed from the product. */
@RestController
@RequestMapping("/api/handovers/authority")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasRole('ADMINISTRATOR')")
public class HandoverAuthorityController {
    private final HandoverAuthorityService service;
    private final HandoverUserContext users;

    public HandoverAuthorityController(HandoverAuthorityService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @PostMapping("/grants")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public HandoverAuthorityService.Result createGrant(Authentication authentication,
            @RequestBody HandoverAuthorityService.GrantCreate create) {
        return service.createGrant(users.administrator(authentication), create);
    }

    @GetMapping("/grants/{id}")
    public HandoverAuthorityService.Grant grant(Authentication authentication, @PathVariable UUID id) {
        return service.grant(users.administrator(authentication), id);
    }

    @PostMapping("/grants/{id}/revoke")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public HandoverAuthorityService.Result revoke(Authentication authentication, @PathVariable UUID id,
            @RequestBody HandoverAuthorityService.Revoke revoke) {
        return service.revokeGrant(users.administrator(authentication), id, revoke);
    }
}