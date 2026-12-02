package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverCalendarService;
import com.superhumans.shifthandover.service.HandoverDepartmentService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import com.superhumans.service.PermissionService;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Department options derived from real prescription-list/handover data; no department is invented. */
@RestController
@RequestMapping("/api/handovers/departments")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR','NURSE') or @permissionService.has('MODULE_HANDOVER_ACCESS')")
public class HandoverDepartmentController {
    private final HandoverDepartmentService service;
    private final HandoverCalendarService calendar;
    private final HandoverUserContext users;
    private final PermissionService permissionService;

    public HandoverDepartmentController(HandoverDepartmentService service, HandoverCalendarService calendar,
            HandoverUserContext users, PermissionService permissionService) {
        this.service = service;
        this.calendar = calendar;
        this.users = users;
        this.permissionService = permissionService;
    }

    @GetMapping
    public List<HandoverDepartmentService.Option> list(Authentication authentication) {
        return service.list(users.actor(authentication));
    }

    /** Full registry for administrators and delegated managers; the clinical list stays membership-scoped. */
    @GetMapping("/registry")
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('HANDOVER_DEPARTMENT_MANAGE')")
    public List<HandoverDepartmentService.Option> registry(Authentication authentication) {
        return service.registry(users.administratorOrPermission(authentication, "HANDOVER_DEPARTMENT_MANAGE"));
    }

    @PutMapping("/{departmentId}/name")
    @PreAuthorize("hasRole('ADMINISTRATOR') or @permissionService.has('HANDOVER_DEPARTMENT_MANAGE')")
    public HandoverDepartmentService.NameView rename(Authentication authentication,
            @PathVariable UUID departmentId, @RequestBody HandoverDepartmentService.NameInput input) {
        var view = service.rename(users.administratorOrPermission(authentication, "HANDOVER_DEPARTMENT_MANAGE"),
                departmentId, input);
        // A newly registered department gets its operational calendar window immediately.
        calendar.ensureRegisteredDepartment(view.departmentId());
        return view;
    }
}