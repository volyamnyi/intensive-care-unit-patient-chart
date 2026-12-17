package com.superhumans.service;

import com.superhumans.entity.core.PermissionCodes;
import com.superhumans.entity.core.RolePermission;
import com.superhumans.entity.core.UserRole;
import com.superhumans.equipment.EquipmentFeatureGate;
import com.superhumans.exception.BadRequestException;
import com.superhumans.repository.core.PermissionRepository;
import com.superhumans.repository.core.RolePermissionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PermissionServiceTest {

    @Mock
    private PermissionRepository permissionRepository;

    @Mock
    private RolePermissionRepository rolePermissionRepository;

    @Mock
    private AuditService auditService;

    @Mock
    private com.superhumans.audit.AuditEventRecorder auditEventRecorder;

    @Mock
    private EquipmentFeatureGate equipmentGate;

    private PermissionService permissionService;

    /** Backing store of the mock repository; grows/shrinks on save/delete. */
    private final List<RolePermission> grants = new ArrayList<>();

    @BeforeEach
    void setUp() {
        permissionService = new PermissionService(permissionRepository, rolePermissionRepository,
                auditService, auditEventRecorder, equipmentGate);
        lenient().when(equipmentGate.enabled()).thenReturn(true);
        lenient().when(rolePermissionRepository.count()).thenAnswer(inv -> (long) grants.size());
        lenient().when(rolePermissionRepository.findAll()).thenAnswer(inv -> new ArrayList<>(grants));
        lenient().when(rolePermissionRepository.save(any(RolePermission.class))).thenAnswer(inv -> {
            RolePermission rp = inv.getArgument(0);
            grants.add(rp);
            return rp;
        });
        lenient().doAnswer(inv -> {
            grants.remove(inv.getArgument(0));
            return null;
        }).when(rolePermissionRepository).delete(any(RolePermission.class));
        lenient().when(rolePermissionRepository.findByRoleAndPermissionCode(any(), any())).thenAnswer(inv -> {
            UserRole role = inv.getArgument(0);
            String code = inv.getArgument(1);
            return grants.stream()
                    .filter(rp -> rp.getRole() == role && rp.getPermissionCode().equals(code))
                    .findFirst();
        });
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(UserRole role) {
        var auth = new UsernamePasswordAuthenticationToken(
                "user", 1L, List.of(() -> "ROLE_" + role.name()));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @Test
    void has_currentRoleWithGrant_returnsTrue() {
        grants.add(RolePermission.builder().role(UserRole.DOCTOR)
                .permissionCode(PermissionCatalog.EPISODE_CREATE).build());
        authenticate(UserRole.DOCTOR);

        assertThat(permissionService.has(PermissionCatalog.EPISODE_CREATE)).isTrue();
        assertThat(permissionService.has(PermissionCatalog.REOPEN_DAY)).isFalse();
    }

    @Test
    void has_anonymous_returnsFalse() {
        SecurityContextHolder.clearContext();

        assertThat(permissionService.has(PermissionCatalog.EPISODE_CREATE)).isFalse();
    }

    @Test
    void has_unknownAuthority_ignored() {
        var auth = new UsernamePasswordAuthenticationToken(
                "user", 1L, List.of(() -> "ROLE_UNKNOWN"));
        SecurityContextHolder.getContext().setAuthentication(auth);

        assertThat(permissionService.has(PermissionCatalog.EPISODE_CREATE)).isFalse();
    }

    @Test
    void hasForRole_usesRuntimeMatrix() {
        grants.add(RolePermission.builder().role(UserRole.NURSE)
                .permissionCode(PermissionCatalog.VITALS_ENTER).build());

        assertThat(permissionService.hasForRole(UserRole.NURSE, PermissionCatalog.VITALS_ENTER)).isTrue();
        assertThat(permissionService.hasForRole(UserRole.NURSE, PermissionCatalog.PRESCRIPTION_CREATE)).isFalse();
    }

    @Test
    void permissionsFor_returnsEffectiveCodes() {
        grants.add(RolePermission.builder().role(UserRole.ADMINISTRATOR)
                .permissionCode(PermissionCatalog.AUDIT_ACCESS).build());

        assertThat(permissionService.permissionsFor(UserRole.ADMINISTRATOR))
                .containsExactly(PermissionCatalog.AUDIT_ACCESS);
    }

    @Test
    void matrix_defaultDenyForRolesWithoutGrants() {
        grants.add(RolePermission.builder().role(UserRole.DOCTOR)
                .permissionCode(PermissionCatalog.PATIENT_VIEW).build());

        Map<UserRole, Set<String>> matrix = permissionService.matrix();

        assertThat(matrix).containsKeys(UserRole.DOCTOR);
        // Roles without any grant rows are absent from the map (default deny).
        assertThat(matrix).doesNotContainKeys(UserRole.NURSE, UserRole.ADMINISTRATOR,
                UserRole.PROSTHETIST, UserRole.PROSTHETICS_ADMINISTRATOR);
        assertThat(matrix.get(UserRole.DOCTOR)).containsExactly(PermissionCatalog.PATIENT_VIEW);
    }

    @Test
    void setRolePermission_grant_persistsAndAudits() {
        authenticate(UserRole.ADMINISTRATOR);

        permissionService.setRolePermission(UserRole.NURSE, PermissionCatalog.EPISODE_CREATE, true);

        assertThat(grants).anyMatch(rp -> rp.getRole() == UserRole.NURSE
                && rp.getPermissionCode().equals(PermissionCatalog.EPISODE_CREATE));
        ArgumentCaptor<String> actionCaptor = ArgumentCaptor.forClass(String.class);
        verify(auditService).logAction(eq("RolePermission"), eq(null), actionCaptor.capture(), eq(1L));
        assertThat(actionCaptor.getValue())
                .isEqualTo("PERMISSION_GRANT:NURSE:EPISODE_CREATE");
        ArgumentCaptor<com.superhumans.audit.AuditEvent> eventCaptor =
                ArgumentCaptor.forClass(com.superhumans.audit.AuditEvent.class);
        verify(auditEventRecorder).record(eventCaptor.capture());
        assertThat(eventCaptor.getValue().action()).isEqualTo("platform.rbac.permission.grant");
        assertThat(eventCaptor.getValue().outcome())
                .isEqualTo(com.superhumans.audit.AuditEvent.AuditOutcome.SUCCESS);
        // Cache invalidated: fresh read reflects the grant.
        assertThat(permissionService.hasForRole(UserRole.NURSE, PermissionCatalog.EPISODE_CREATE)).isTrue();
    }

    @Test
    void setRolePermission_revoke_persistsAndAudits() {
        grants.add(RolePermission.builder().role(UserRole.NURSE)
                .permissionCode(PermissionCatalog.EPISODE_CREATE).build());
        authenticate(UserRole.ADMINISTRATOR);

        permissionService.setRolePermission(UserRole.NURSE, PermissionCatalog.EPISODE_CREATE, false);

        assertThat(grants).noneMatch(rp -> rp.getRole() == UserRole.NURSE
                && rp.getPermissionCode().equals(PermissionCatalog.EPISODE_CREATE));
        ArgumentCaptor<String> actionCaptor = ArgumentCaptor.forClass(String.class);
        verify(auditService).logAction(eq("RolePermission"), eq(null), actionCaptor.capture(), eq(1L));
        assertThat(actionCaptor.getValue())
                .isEqualTo("PERMISSION_REVOKE:NURSE:EPISODE_CREATE");
        assertThat(permissionService.hasForRole(UserRole.NURSE, PermissionCatalog.EPISODE_CREATE)).isFalse();
    }

    @Test
    void setRolePermission_noStateChange_isNoop() {
        // NURSE does not hold EPISODE_CREATE; revoking it must be a no-op.
        authenticate(UserRole.ADMINISTRATOR);

        permissionService.setRolePermission(UserRole.NURSE, PermissionCatalog.EPISODE_CREATE, false);

        verify(auditService, never()).logAction(eq("RolePermission"), eq(null), any(), eq(1L));
    }

    @Test
    void seedIfEmpty_seedsDefinitionsAndDefaultMatrix() {
        when(permissionRepository.count()).thenReturn(0L);

        // Trigger lazy loading of grants.
        permissionService.permissionsFor(UserRole.DOCTOR);

        ArgumentCaptor<List> definitionsCaptor = ArgumentCaptor.forClass(List.class);
        verify(permissionRepository).saveAll(definitionsCaptor.capture());
        assertThat(definitionsCaptor.getValue()).hasSize(PermissionCatalog.definitions().size());
        ArgumentCaptor<List> grantsCaptor = ArgumentCaptor.forClass(List.class);
        verify(rolePermissionRepository).saveAll(grantsCaptor.capture());
        assertThat(grantsCaptor.getValue()).hasSizeGreaterThan(0);
    }

    @Test
    void seedIfEmpty_skippedWhenPermissionsExist() {
        when(permissionRepository.count()).thenReturn(1L);
        lenient().when(rolePermissionRepository.count()).thenReturn(1L);

        permissionService.permissionsFor(UserRole.DOCTOR);

        verify(permissionRepository, never()).saveAll(any());
        verify(rolePermissionRepository, never()).saveAll(any());
    }

    @Test
    void catalog_containsAllDefinedCodes() {
        assertThat(permissionService.catalog()).hasSize(40);
        assertThat(permissionService.catalog().stream().map(PermissionCatalog.Def::category).distinct())
                .hasSize(6)
                .contains("Обладнання");
        assertThat(PermissionCatalog.allCodes())
                .contains(PermissionCatalog.EPISODE_CREATE, PermissionCatalog.AUDIT_ACCESS,
                        PermissionCatalog.AUDIT_SECURITY_ACCESS,
                        PermissionCatalog.MODULE_ICU_ACCESS,
                        PermissionCatalog.MODULE_MEDICATION_ACCESS,
                        PermissionCatalog.MODULE_PROSTHETICS_ACCESS,
                        PermissionCatalog.MODULE_ADMIN_ACCESS,
                        PermissionCatalog.PRESCRIPTION_LIST_CREATE,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_VIEW,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_VIEW_ALL,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_PATIENT_VIEW,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_QUALITY_VIEW,
                        PermissionCatalog.MODULE_HANDOVER_ACCESS,
                        PermissionCodes.EQUIPMENT_MANAGE, PermissionCodes.EQUIPMENT_CHECK,
                        PermissionCodes.EQUIPMENT_CORRECT, PermissionCodes.EQUIPMENT_HISTORY);
    }

    @Test
    void defaultMatrix_grantsSecurityAuditAccessToAuditorOnly() {
        Map<UserRole, Set<String>> matrix = PermissionCatalog.defaultMatrix();

        assertThat(matrix.get(UserRole.AUDITOR)).contains(PermissionCatalog.AUDIT_SECURITY_ACCESS);
        assertThat(matrix.get(UserRole.ADMINISTRATOR))
                .contains(PermissionCatalog.AUDIT_ACCESS)
                .doesNotContain(PermissionCatalog.AUDIT_SECURITY_ACCESS);
    }

    @Test
    void defaultMatrix_grantsModuleNavigationPerRole() {
        Map<UserRole, Set<String>> matrix = PermissionCatalog.defaultMatrix();

        assertThat(matrix.get(UserRole.DOCTOR))
                .contains(PermissionCatalog.MODULE_ICU_ACCESS, PermissionCatalog.MODULE_MEDICATION_ACCESS)
                .doesNotContain(PermissionCatalog.MODULE_PROSTHETICS_ACCESS, PermissionCatalog.MODULE_ADMIN_ACCESS);
        assertThat(matrix.get(UserRole.NURSE))
                .contains(PermissionCatalog.MODULE_ICU_ACCESS, PermissionCatalog.MODULE_MEDICATION_ACCESS)
                .doesNotContain(PermissionCatalog.MODULE_HANDOVER_ACCESS);
        assertThat(matrix.get(UserRole.ADMINISTRATOR))
                .contains(PermissionCatalog.MODULE_ADMIN_ACCESS)
                .doesNotContain(PermissionCatalog.MODULE_PROSTHETICS_ACCESS);
        assertThat(matrix.get(UserRole.PROSTHETIST))
                .contains(PermissionCatalog.MODULE_PROSTHETICS_ACCESS)
                .doesNotContain(PermissionCatalog.MODULE_ICU_ACCESS);
        assertThat(matrix.get(UserRole.PROSTHETICS_ADMINISTRATOR))
                .contains(PermissionCatalog.MODULE_PROSTHETICS_ACCESS);
        // First-login directory role: authenticated with zero permissions (decision D4).
        assertThat(matrix.get(UserRole.GUEST)).isEmpty();
    }

    @Test
    void defaultMatrix_matchesApprovedAccessTable() {
        Map<UserRole, Set<String>> matrix = PermissionCatalog.defaultMatrix();

        assertThat(matrix.get(UserRole.DOCTOR))
                .contains(PermissionCatalog.EPISODE_CREATE, PermissionCatalog.SIGN_DOCTOR,
                        PermissionCatalog.PRESCRIPTION_CREATE, PermissionCatalog.PATIENT_VIEW,
                        PermissionCatalog.SCALE_APACHE_SOFA, PermissionCatalog.SCALE_CAMICU_BRADEN_RASS);
        assertThat(matrix.get(UserRole.DOCTOR))
                .doesNotContain(PermissionCatalog.SIGN_NURSE, PermissionCatalog.PRESCRIPTION_EXECUTE,
                        PermissionCatalog.VITALS_ENTER);
        assertThat(matrix.get(UserRole.NURSE))
                .contains(PermissionCatalog.SIGN_NURSE, PermissionCatalog.PRESCRIPTION_EXECUTE,
                        PermissionCatalog.VITALS_ENTER, PermissionCatalog.PATIENT_VIEW)
                .doesNotContain(PermissionCatalog.EPISODE_CREATE, PermissionCatalog.REOPEN_DAY);
        assertThat(matrix.get(UserRole.HEAD_OF_DEPARTMENT))
                .contains(PermissionCatalog.REOPEN_DAY, PermissionCatalog.SIGN_DOCTOR);
        assertThat(matrix.get(UserRole.ADMINISTRATOR))
                .containsExactlyInAnyOrder(PermissionCatalog.PATIENT_VIEW, PermissionCatalog.AUDIT_ACCESS,
                        PermissionCatalog.MODULE_ADMIN_ACCESS,
                        PermissionCatalog.HANDOVER_VIEW, PermissionCatalog.HANDOVER_SUBMIT_ACCEPT,
                        PermissionCatalog.MODULE_HANDOVER_ACCESS);
        /**
         * A prosthetist provisions the MIS order they are about to work on, so
         * they need PROSTHETICS_ORDER_MANAGE. #369 re-gated the provision write
         * behind this code instead of the read-level PROSTHETICS_DASHBOARD grant;
         * without also granting it to the role, the setup wizard dead-ended at
         * step 2 with a 403 for the only role that may create instances.
         * Template management stays admin-only.
         */
        assertThat(matrix.get(UserRole.PROSTHETIST))
                .contains(PermissionCatalog.PROSTHETICS_DASHBOARD, PermissionCatalog.PROSTHETICS_STEP_COMPLETE,
                        PermissionCatalog.PROSTHETICS_ORDER_MANAGE)
                .doesNotContain(PermissionCatalog.PROSTHETICS_TEMPLATE_MANAGE);
        assertThat(matrix.get(UserRole.PROSTHETICS_ADMINISTRATOR))
                .contains(PermissionCatalog.PROSTHETICS_TEMPLATE_MANAGE,
                        PermissionCatalog.PROSTHETICS_ORDER_MANAGE);
    }

    @Test
    void defaultMatrix_grantsProductionMonitoringPerRole() {
        Map<UserRole, Set<String>> matrix = PermissionCatalog.defaultMatrix();

        // Administrator of prosthetics manufacturing holds the full production scope (epic #271).
        assertThat(matrix.get(UserRole.PROSTHETICS_ADMINISTRATOR))
                .contains(PermissionCatalog.PROSTHETICS_PRODUCTION_VIEW,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_VIEW_ALL,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_PATIENT_VIEW,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_QUALITY_VIEW);
        // Prosthetist sees the dashboard and quality data, but not the team scope or patient details.
        assertThat(matrix.get(UserRole.PROSTHETIST))
                .contains(PermissionCatalog.PROSTHETICS_PRODUCTION_VIEW,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_QUALITY_VIEW)
                .doesNotContain(PermissionCatalog.PROSTHETICS_PRODUCTION_VIEW_ALL,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_PATIENT_VIEW);
        // Head of department sees the team scope, but no patient personal data by default.
        assertThat(matrix.get(UserRole.HEAD_OF_DEPARTMENT))
                .contains(PermissionCatalog.PROSTHETICS_PRODUCTION_VIEW,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_VIEW_ALL)
                .doesNotContain(PermissionCatalog.PROSTHETICS_PRODUCTION_PATIENT_VIEW,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_QUALITY_VIEW);
        // No other role holds production codes by default.
        assertThat(matrix.get(UserRole.DOCTOR))
                .doesNotContain(PermissionCatalog.PROSTHETICS_PRODUCTION_VIEW,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_VIEW_ALL,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_PATIENT_VIEW,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_QUALITY_VIEW);
        assertThat(matrix.get(UserRole.NURSE))
                .doesNotContain(PermissionCatalog.PROSTHETICS_PRODUCTION_VIEW,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_VIEW_ALL,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_PATIENT_VIEW,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_QUALITY_VIEW);
        assertThat(matrix.get(UserRole.ADMINISTRATOR))
                .doesNotContain(PermissionCatalog.PROSTHETICS_PRODUCTION_VIEW,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_VIEW_ALL,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_PATIENT_VIEW,
                        PermissionCatalog.PROSTHETICS_PRODUCTION_QUALITY_VIEW);
    }

    @Test
    void permissionsForUser_mergesWorkerLevelWithoutMutatingTheRole() {
        grants.add(RolePermission.builder().role(UserRole.DOCTOR)
                .permissionCode(PermissionCatalog.PATIENT_VIEW).build());
        when(permissionRepository.equipmentAccess(7L)).thenReturn(Optional.of("WORKER"));

        Set<String> effective = permissionService.permissionsForUser(UserRole.DOCTOR, 7L);

        assertThat(effective).contains(PermissionCatalog.PATIENT_VIEW, PermissionCodes.EQUIPMENT_CHECK)
                .doesNotContain(PermissionCodes.EQUIPMENT_HISTORY,
                        PermissionCodes.EQUIPMENT_MANAGE, PermissionCodes.EQUIPMENT_CORRECT);
        assertThat(permissionService.permissionsFor(UserRole.DOCTOR))
                .doesNotContain(PermissionCodes.EQUIPMENT_CHECK);
    }

    @Test
    void permissionsForUser_managerLevelGetsAllFourEquipmentCodes() {
        when(permissionRepository.equipmentAccess(8L)).thenReturn(Optional.of("MANAGER"));

        assertThat(permissionService.permissionsForUser(UserRole.NURSE, 8L))
                .contains(PermissionCodes.EQUIPMENT_CHECK, PermissionCodes.EQUIPMENT_HISTORY,
                        PermissionCodes.EQUIPMENT_MANAGE, PermissionCodes.EQUIPMENT_CORRECT);
    }

    @Test
    void permissionsForUser_noneLevelAndGuestAddNothing() {
        when(permissionRepository.equipmentAccess(9L)).thenReturn(Optional.of("NONE"));

        assertThat(permissionService.permissionsForUser(UserRole.NURSE, 9L))
                .doesNotContain(PermissionCodes.EQUIPMENT_CHECK);
        assertThat(permissionService.permissionsForUser(UserRole.GUEST, 9L)).isEmpty();
    }

    @Test
    void administratorOwnsEveryEquipmentOperationWithoutAPersonalLevel() {
        authenticate(UserRole.ADMINISTRATOR);

        assertThat(permissionService.hasAny(PermissionCodes.EQUIPMENT_MANAGE)).isTrue();
        assertThat(permissionService.has(PermissionCodes.EQUIPMENT_HISTORY)).isTrue();
        assertThat(permissionService.permissionsForUser(UserRole.ADMINISTRATOR, 5L))
                .contains(PermissionCodes.EQUIPMENT_CHECK, PermissionCodes.EQUIPMENT_HISTORY,
                        PermissionCodes.EQUIPMENT_MANAGE, PermissionCodes.EQUIPMENT_CORRECT);
        verify(permissionRepository, never()).equipmentAccess(anyLong());
    }

    @Test
    void twoUsersOfTheSameRoleSeeDifferentPersonalLevels() {
        when(permissionRepository.equipmentAccess(21L)).thenReturn(Optional.of("MANAGER"));
        when(permissionRepository.equipmentAccess(22L)).thenReturn(Optional.of("WORKER"));

        Set<String> manager = permissionService.permissionsForUser(UserRole.NURSE, 21L);
        Set<String> worker = permissionService.permissionsForUser(UserRole.NURSE, 22L);

        assertThat(manager).contains(PermissionCodes.EQUIPMENT_CHECK, PermissionCodes.EQUIPMENT_HISTORY,
                PermissionCodes.EQUIPMENT_MANAGE, PermissionCodes.EQUIPMENT_CORRECT);
        assertThat(worker).contains(PermissionCodes.EQUIPMENT_CHECK)
                .doesNotContain(PermissionCodes.EQUIPMENT_HISTORY,
                        PermissionCodes.EQUIPMENT_MANAGE, PermissionCodes.EQUIPMENT_CORRECT);
        // The personal level never leaks into the role snapshot.
        assertThat(permissionService.permissionsFor(UserRole.NURSE))
                .doesNotContain(PermissionCodes.EQUIPMENT_CHECK);

        // MANAGER -> NONE leaves only the role matrix for that user.
        when(permissionRepository.equipmentAccess(21L)).thenReturn(Optional.of("NONE"));
        assertThat(permissionService.permissionsForUser(UserRole.NURSE, 21L))
                .doesNotContain(PermissionCodes.EQUIPMENT_CHECK);
        assertThat(worker).contains(PermissionCodes.EQUIPMENT_CHECK);
    }

    @Test
    void permissionsForUser_auditorStaysOutsideTheEquipmentCeiling() {
        assertThat(PermissionService.isEquipmentEligible(UserRole.AUDITOR)).isFalse();
        assertThat(PermissionService.isEquipmentEligible(UserRole.GUEST)).isFalse();
        assertThat(PermissionService.isEquipmentEligible(UserRole.NURSE)).isTrue();

        assertThat(permissionService.permissionsForUser(UserRole.AUDITOR, 11L))
                .doesNotContain(PermissionCodes.EQUIPMENT_CHECK);
        verify(permissionRepository, never()).equipmentAccess(anyLong());
    }

    @Test
    void hasAny_equipmentCodesConsultTheActualUserId() {
        authenticate(UserRole.DOCTOR);
        when(permissionRepository.equipmentAccess(1L)).thenReturn(Optional.of("MANAGER"));

        assertThat(permissionService.hasAny(PermissionCodes.EQUIPMENT_HISTORY)).isTrue();
        assertThat(permissionService.has(PermissionCodes.EQUIPMENT_CORRECT)).isTrue();
    }

    @Test
    void hasAny_withoutEquipmentCodesDoesNotReadThePersonalLevel() {
        authenticate(UserRole.DOCTOR);

        assertThat(permissionService.has(PermissionCatalog.PATIENT_VIEW)).isFalse();
        verify(permissionRepository, never()).equipmentAccess(anyLong());
    }

    @Test
    void gateOff_hidesAndRejectsEquipmentPermissionsEvenWithStaleRows() {
        when(equipmentGate.enabled()).thenReturn(false);
        grants.add(RolePermission.builder().role(UserRole.DOCTOR)
                .permissionCode(PermissionCodes.EQUIPMENT_CHECK).build());

        assertThat(permissionService.hasForRole(UserRole.DOCTOR, PermissionCodes.EQUIPMENT_CHECK)).isFalse();
        assertThat(permissionService.permissionsFor(UserRole.DOCTOR))
                .doesNotContain(PermissionCodes.EQUIPMENT_CHECK);
        assertThat(permissionService.permissionsForUser(UserRole.DOCTOR, 7L))
                .doesNotContain(PermissionCodes.EQUIPMENT_CHECK);
        assertThat(permissionService.catalog()).hasSize(36)
                .noneMatch(def -> PermissionCodes.isEquipment(def.code()));
        assertThatThrownBy(() -> permissionService.setRolePermission(
                UserRole.DOCTOR, PermissionCodes.EQUIPMENT_CHECK, true))
                .isInstanceOf(BadRequestException.class);
        verify(permissionRepository, never()).equipmentAccess(anyLong());
    }
}
