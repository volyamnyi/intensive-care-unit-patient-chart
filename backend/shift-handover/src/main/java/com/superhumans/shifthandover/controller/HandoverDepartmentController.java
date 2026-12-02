package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverDepartmentService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Clinical department options derived from real prescription-list data; nothing is invented. */
@RestController
@RequestMapping("/api/handovers/departments")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR','NURSE') or @permissionService.has('MODULE_HANDOVER_ACCESS')")
public class HandoverDepartmentController {
    private final HandoverDepartmentService service;
    private final HandoverUserContext users;

    public HandoverDepartmentController(HandoverDepartmentService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping
    public List<HandoverDepartmentService.Option> list(Authentication authentication) {
        return service.list(users.actor(authentication));
    }
}