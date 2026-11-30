package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverAuthorityService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import com.superhumans.service.PermissionService;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Explicit bootstrap/authority API; never grants clinical confirmation by role. */
@RestController
@RequestMapping("/api/handovers/authority")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('HANDOVER_MEMBER_MANAGE')")
public class HandoverAuthorityController {
    private final HandoverAuthorityService service;
    private final HandoverUserContext users;
    private final PermissionService permissionService;

    public HandoverAuthorityController(HandoverAuthorityService service, HandoverUserContext users,
            PermissionService permissionService) {
        this.service = service;
        this.users = users;
        this.permissionService = permissionService;
    }

    @GetMapping("/departments/{department}/members/{userId}")
    public HandoverAuthorityService.Membership member(Authentication authentication,
            @PathVariable UUID department, @PathVariable long userId) {
        return service.membership(users.administratorOrPermission(authentication, "HANDOVER_MEMBER_MANAGE"), department, userId);
    }

    @GetMapping("/departments/{department}/members")
    public List<HandoverAuthorityService.Membership> members(Authentication authentication,
            @PathVariable UUID department) {
        return service.members(users.administratorOrPermission(authentication, "HANDOVER_MEMBER_MANAGE"), department);
    }

    @PutMapping("/departments/{department}/members/{userId}")
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('HANDOVER_MEMBER_MANAGE')")
    public HandoverAuthorityService.Result changeMember(Authentication authentication,
            @PathVariable UUID department, @PathVariable long userId,
            @RequestBody HandoverAuthorityService.MemberChange change) {
        return service.changeMember(users.administratorOrPermission(authentication, "HANDOVER_MEMBER_MANAGE"), department, userId, change);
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
