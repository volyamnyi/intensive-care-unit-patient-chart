package com.superhumans.service;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.DataClass;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.AuditEventRecorder;
import com.superhumans.entity.core.Permission;
import com.superhumans.entity.core.PermissionCodes;
import com.superhumans.entity.core.RolePermission;
import com.superhumans.entity.core.UserRole;
import com.superhumans.equipment.EquipmentFeatureGate;
import com.superhumans.exception.BadRequestException;
import com.superhumans.repository.core.PermissionRepository;
import com.superhumans.repository.core.RolePermissionRepository;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dynamic role-based access control. The effective permission of a role is
 * stored in {@code role_permissions} (default deny) and is managed by the
 * administrator through the admin interface. Method security refers to this
 * service from {@code @PreAuthorize("@permissionService.has('CODE')")}.
 *
 * <p>Seeding: when the {@code permissions} catalog is empty the definitions are
 * re-created from {@link PermissionCatalog}; when {@code role_permissions} is
 * empty the default matrix is re-seeded. Runtime changes made by the
 * administrator are never overwritten as long as at least one grant row exists.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PermissionService {

    private final PermissionRepository permissionRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final AuditService auditService;
    private final AuditEventRecorder auditEventRecorder;
    private final EquipmentFeatureGate equipmentGate;

    /**
     * Roles allowed to reach the equipment URL ceiling. Mirrors
     * {@code ClinicalSecurityRules.CLINICAL_ROLES}: AUDITOR and GUEST are
     * deliberately outside it. Personal access supplements these roles only.
     */
    private static final Set<UserRole> EQUIPMENT_ROLES = Set.of(
            UserRole.DOCTOR, UserRole.NURSE, UserRole.HEAD_OF_DEPARTMENT, UserRole.ADMINISTRATOR,
            UserRole.ADJACENT_SPECIALIST, UserRole.PROSTHETIST, UserRole.PROSTHETICS_ADMINISTRATOR);

    public static boolean isEquipmentEligible(UserRole role) {
        return role != null && EQUIPMENT_ROLES.contains(role);
    }

    private volatile Map<UserRole, Set<String>> grantsCache;

    /**
     * Whether the current user holds the permission. Role grants are checked
     * first; equipment codes additionally consult the personal access level of
     * the actual authenticated user (never the synthetic system id 0).
     */
    public boolean has(String permissionCode) {
        return hasAny(permissionCode);
    }

    /** Whether the current user holds any of the permissions. */
    public boolean hasAny(String... permissionCodes) {
        UserRole role = currentRole();
        if (role == null) {
            return false;
        }
        boolean equipmentRequested = false;
        for (String code : permissionCodes) {
            if (hasForRole(role, code)) {
                return true;
            }
            equipmentRequested |= PermissionCodes.isEquipment(code);
        }
        if (!equipmentRequested || !equipmentGate.enabled() || !isEquipmentEligible(role)) {
            return false;
        }
        // The administrator role owns every operation of an enabled feature;
        // keep has/hasAny consistent with the role-gated controllers.
        if (role == UserRole.ADMINISTRATOR) {
            return true;
        }
        Long userId = currentUserIdOrNull();
        if (userId == null || userId <= 0) {
            return false;
        }
        Set<String> personal = equipmentPermissions(userId);
        for (String code : permissionCodes) {
            if (personal.contains(code)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the given role holds the permission in the runtime matrix.
     * Equipment grants left over from a previous ON build are ignored when the
     * provenance gate is OFF, even if the rows still exist in the database.
     */
    public boolean hasForRole(UserRole role, String permissionCode) {
        if (!equipmentGate.enabled() && PermissionCodes.isEquipment(permissionCode)) {
            return false;
        }
        return grants().getOrDefault(role, Collections.emptySet()).contains(permissionCode);
    }

    /** Effective permission codes of the given role (strictly the matrix). */
    public Set<String> permissionsFor(UserRole role) {
        Set<String> effective = new HashSet<>(grants().getOrDefault(role, Collections.emptySet()));
        if (!equipmentGate.enabled()) {
            effective.removeIf(PermissionCodes::isEquipment);
        }
        return effective;
    }

    /**
     * Effective permissions of a concrete user: the role matrix plus the
     * personal equipment level. Personal grants are added to a new set and are
     * never cached on the role.
     */
    public Set<String> permissionsForUser(UserRole role, long userId) {
        Set<String> permissions = permissionsFor(role);
        if (!isEquipmentEligible(role) || !equipmentGate.enabled() || userId <= 0) {
            return permissions;
        }
        if (role == UserRole.ADMINISTRATOR) {
            permissions.addAll(PermissionCodes.equipmentCodes());
            return permissions;
        }
        permissions.addAll(equipmentPermissions(userId));
        return permissions;
    }

    private Set<String> equipmentPermissions(long userId) {
        if (!equipmentGate.enabled() || userId <= 0) {
            return Set.of();
        }
        String level = permissionRepository.equipmentAccess(userId).orElse(null);
        if ("MANAGER".equals(level)) {
            return PermissionCodes.equipmentCodes();
        }
        if ("WORKER".equals(level)) {
            return Set.of(PermissionCodes.EQUIPMENT_CHECK);
        }
        return Set.of();
    }

    private Long currentUserIdOrNull() {
        return com.superhumans.util.AuthUsers.idOrNull(
                SecurityContextHolder.getContext().getAuthentication());
    }

    /** Full role-permission matrix (unmodifiable view). */
    public Map<UserRole, Set<String>> matrix() {
        Map<UserRole, Set<String>> source = grants();
        if (equipmentGate.enabled()) {
            return Collections.unmodifiableMap(source);
        }
        Map<UserRole, Set<String>> filtered = new EnumMap<>(UserRole.class);
        source.forEach((role, codes) -> {
            Set<String> copy = new HashSet<>(codes);
            copy.removeIf(PermissionCodes::isEquipment);
            if (!copy.isEmpty()) {
                filtered.put(role, copy);
            }
        });
        return Collections.unmodifiableMap(filtered);
    }

    /** Definitions of the active permission catalog, ordered as declared. */
    public List<PermissionCatalog.Def> catalog() {
        if (equipmentGate.enabled()) {
            return PermissionCatalog.definitions();
        }
        return PermissionCatalog.definitions().stream()
                .filter(def -> !PermissionCodes.isEquipment(def.code()))
                .toList();
    }

    /**
     * Grant or revoke a permission for a role. Persists the change and writes
     * an audit record. The in-memory cache is invalidated on every change.
     */
    @Transactional
    public void setRolePermission(UserRole role, String permissionCode, boolean granted) {
        if (granted && !equipmentGate.enabled() && PermissionCodes.isEquipment(permissionCode)) {
            throw new BadRequestException("Права обладнання недоступні поза цільовою гілкою");
        }
        boolean currentlyGranted = hasForRole(role, permissionCode);
        if (granted == currentlyGranted) {
            return;
        }
        if (granted) {
            rolePermissionRepository.save(RolePermission.builder()
                    .role(role)
                    .permissionCode(permissionCode)
                    .build());
            log.info("Permission {} granted to role {}", permissionCode, role);
        } else {
            rolePermissionRepository.findByRoleAndPermissionCode(role, permissionCode)
                    .ifPresent(rolePermissionRepository::delete);
            log.info("Permission {} revoked from role {}", permissionCode, role);
        }
        auditService.logAction("RolePermission", null,
                "PERMISSION_" + (granted ? "GRANT" : "REVOKE") + ":" + role + ":" + permissionCode,
                currentUserId());
        auditEventRecorder.record(AuditEvent.builder()
                .actor(AuditActorResolver.fromAuthentication(
                        SecurityContextHolder.getContext().getAuthentication()))
                .eventClass(EventClass.SECURITY)
                .module("platform")
                .functionalArea("rbac")
                .action(granted ? "platform.rbac.permission.grant" : "platform.rbac.permission.revoke")
                .actionType(granted ? ActionType.PERMISSION_GRANT : ActionType.PERMISSION_REVOKE)
                .target(new AuditEvent.AuditTarget(
                        "RolePermission", role.name() + ":" + permissionCode, null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditEvent.AuditChange.fieldOnly(
                        "permissionCode", AuditEvent.ChangeType.SET, DataClass.IDENTIFIER)))
                .source(AuditEvent.AuditSource.ADMIN_TOOL)
                .build());
        invalidate();
    }

    /** Role of the currently authenticated user, or {@code null} when anonymous. */
    public UserRole currentRole() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return null;
        }
        for (GrantedAuthority authority : auth.getAuthorities()) {
            String value = authority.getAuthority();
            if (value != null && value.startsWith("ROLE_")) {
                try {
                    return UserRole.valueOf(value.substring("ROLE_".length()));
                } catch (IllegalArgumentException e) {
                    // Unknown role authority — ignore, keep scanning.
                }
            }
        }
        return null;
    }

    private Long currentUserId() {
        return com.superhumans.util.AuthUsers.currentIdOrSystem();
    }

    private Map<UserRole, Set<String>> grants() {
        Map<UserRole, Set<String>> cached = grantsCache;
        if (cached == null) {
            synchronized (this) {
                cached = grantsCache;
                if (cached == null) {
                    cached = loadGrants();
                    grantsCache = cached;
                }
            }
        }
        return cached;
    }

    private Map<UserRole, Set<String>> loadGrants() {
        seedIfEmpty();
        Map<UserRole, Set<String>> map = new EnumMap<>(UserRole.class);
        for (RolePermission rp : rolePermissionRepository.findAll()) {
            map.computeIfAbsent(rp.getRole(), k -> new HashSet<>()).add(rp.getPermissionCode());
        }
        return map;
    }

    private void seedIfEmpty() {
        if (permissionRepository.count() == 0) {
            List<Permission> definitions = catalog().stream()
                    .map(d -> Permission.builder()
                            .code(d.code())
                            .label(d.label())
                            .description(d.description())
                            .category(d.category())
                            .build())
                    .toList();
            permissionRepository.saveAll(definitions);
            log.info("Seeded {} permission definitions", definitions.size());
        }
        if (rolePermissionRepository.count() == 0) {
            List<RolePermission> grants = new ArrayList<>();
            PermissionCatalog.defaultMatrix().forEach((role, codes) -> codes.forEach(code ->
                    grants.add(RolePermission.builder().role(role).permissionCode(code).build())));
            rolePermissionRepository.saveAll(grants);
            log.info("Seeded default role-permission matrix ({} grants)", grants.size());
        }
    }

    private void invalidate() {
        grantsCache = null;
    }

    /** Builds a mutable role→codes map from the given matrix (for DTOs). */
    public static Map<String, List<String>> toCodesByRole(Map<UserRole, Set<String>> matrix) {
        Map<String, List<String>> result = new HashMap<>();
        matrix.forEach((role, codes) -> result.put(role.name(), new ArrayList<>(codes)));
        return result;
    }
}
