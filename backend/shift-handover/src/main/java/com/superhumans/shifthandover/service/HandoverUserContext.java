package com.superhumans.shifthandover.service;

import com.superhumans.entity.core.UserRole;
import com.superhumans.repository.core.UserRepository;
import com.superhumans.service.PermissionService;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

/** Shared-platform identity read adapter; no directory writes or client-selected actors. */
@Service
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
public class HandoverUserContext {
    private final UserRepository users;
    private final PermissionService permissions;

    public HandoverUserContext(UserRepository users) {
        this(users, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public HandoverUserContext(UserRepository users, PermissionService permissions) {
        this.users = users;
        this.permissions = permissions;
    }

    public HandoverService.Actor actor(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new HandoverFailure(401, "UNAUTHORIZED", "Потрібна автентифікація.");
        }
        var user = users.findByLogin(authentication.getName())
                .filter(value -> !Boolean.TRUE.equals(value.getDeleted()))
                .orElseThrow(() -> new HandoverFailure(401, "UNAUTHORIZED", "Сесія недійсна."));
        return new HandoverService.Actor(user.getId(), user.getRole().name());
    }

    public void requireDoctor(long id) {
        boolean valid = users.findById(id).filter(value -> !Boolean.TRUE.equals(value.getDeleted()))
                .filter(value -> java.util.Set.of("DOCTOR", "HEAD_OF_DEPARTMENT").contains(value.getRole().name()))
                .isPresent();
        if (!valid) {
            throw new HandoverFailure(422, "BUSINESS_RULE", "Призначений лікар недоступний.");
        }
    }

    public String requireUserRole(long id, java.util.Set<String> allowedRoles) {
        return users.findById(id).filter(value -> !Boolean.TRUE.equals(value.getDeleted()))
                .map(value -> value.getRole().name()).filter(allowedRoles::contains)
                .orElseThrow(() -> new HandoverFailure(422, "BUSINESS_RULE",
                        "Користувач недоступний або його роль не відповідає повноваженню."));
    }

    public boolean hasRole(long id, String role) {
        return users.findById(id).filter(value -> !Boolean.TRUE.equals(value.getDeleted()))
                .map(value -> value.getRole().name().equals(role)).orElse(false);
    }

    public List<Long> headOfDepartmentIds() {
        return users.findByRole(UserRole.HEAD_OF_DEPARTMENT).stream()
                .filter(value -> !Boolean.TRUE.equals(value.getDeleted()))
                .map(value -> value.getId()).toList();
    }

    public HandoverService.Actor administrator(Authentication authentication) {
        var actor = actor(authentication);
        if (!"ADMINISTRATOR".equals(actor.role())) {
            throw new HandoverFailure(403, "FORBIDDEN", "Поточна роль користувача не є адміністратором.");
        }
        return actor;
    }

    /** Administrator or a user explicitly granted the permission (delegation). */
    public HandoverService.Actor administratorOrPermission(Authentication authentication, String permissionCode) {
        var actor = actor(authentication);
        if ("ADMINISTRATOR".equals(actor.role())) {
            return actor;
        }
        if (permissionCode != null && permissions != null) {
            try {
                if (permissions.hasForRole(
                        com.superhumans.entity.core.UserRole.valueOf(actor.role()), permissionCode)) {
                    return actor;
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        throw new HandoverFailure(403, "FORBIDDEN", "Недостатньо повноважень для цієї дії.");
    }
}
