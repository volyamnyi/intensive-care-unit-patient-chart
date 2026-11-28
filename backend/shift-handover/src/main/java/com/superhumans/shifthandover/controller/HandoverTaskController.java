package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverTaskService;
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
public class HandoverTaskController {
    private final HandoverTaskService service;
    private final HandoverUserContext users;

    public HandoverTaskController(HandoverTaskService service, HandoverUserContext users) {
        this.service = service;
        this.users = users;
    }

    @PostMapping("/{id}/tasks")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverTaskService.TaskView create(Authentication auth, @PathVariable UUID id,
            @RequestParam int revision, @RequestBody HandoverTaskService.TaskCreate input) {
        return service.create(users.actor(auth), id, revision, input);
    }

    @GetMapping("/{id}/tasks")
    public List<HandoverTaskService.TaskView> list(Authentication auth, @PathVariable UUID id) {
        return service.list(users.actor(auth), id);
    }

    @GetMapping("/{id}/tasks/snapshots/{revision}")
    public List<HandoverTaskService.TaskSnapshot> snapshots(Authentication auth, @PathVariable UUID id, @PathVariable int revision) {
        return service.snapshots(users.actor(auth), id, revision);
    }

    @PatchMapping("/tasks/{taskId}")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT','ADMINISTRATOR')")
    public HandoverTaskService.TaskView update(Authentication auth, @PathVariable UUID taskId,
            @RequestBody HandoverTaskService.TaskUpdate input) {
        return service.update(users.actor(auth), taskId, input);
    }
}
