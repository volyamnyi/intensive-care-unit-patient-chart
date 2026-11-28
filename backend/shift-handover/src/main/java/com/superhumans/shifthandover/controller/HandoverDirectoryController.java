package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverDirectoryService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Read-only directories so the UI never asks a user to type a numeric id or UUID. */
@RestController
@RequestMapping("/api/handovers/departments/{departmentId}")
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
@PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
public class HandoverDirectoryController {
    private final HandoverDirectoryService service;
    private final HandoverUserContext users;

    public HandoverDirectoryController(HandoverDirectoryService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping("/doctors")
    public List<HandoverDirectoryService.Doctor> doctors(Authentication authentication,
            @PathVariable UUID departmentId) {
        return service.doctors(users.actor(authentication), departmentId);
    }

    @GetMapping("/episodes")
    public List<HandoverDirectoryService.Episode> episodes(Authentication authentication,
            @PathVariable UUID departmentId) {
        return service.episodes(users.actor(authentication), departmentId);
    }

    @GetMapping("/prescription-lists")
    public List<HandoverDirectoryService.PrescriptionList> prescriptionLists(Authentication authentication,
            @PathVariable UUID departmentId) {
        return service.prescriptionLists(users.actor(authentication), departmentId);
    }
}