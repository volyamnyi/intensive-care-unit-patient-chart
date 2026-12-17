package com.superhumans.entity.core;

import java.util.Set;

/**
 * Canonical RBAC permission-code constants (#427 item 2). This class lives in
 * an allowlisted package ({@code entity.core}), so feature modules may import
 * codes directly instead of re-declaring them as string literals next to the
 * catalog (the drift the {@code codes_matchCatalog} tests used to guard).
 * {@code PermissionCatalog} aliases these same constants for its definitions
 * and default grants — one source of truth, referenced from both sides.
 */
public final class PermissionCodes {

    private PermissionCodes() {
    }

    // Clinical
    public static final String EPISODE_CREATE = "EPISODE_CREATE";
    public static final String CLINICAL_DAY_CREATE = "CLINICAL_DAY_CREATE";
    public static final String SIGN_NURSE = "SIGN_NURSE";
    public static final String SIGN_DOCTOR = "SIGN_DOCTOR";
    public static final String REOPEN_DAY = "REOPEN_DAY";
    public static final String PRESCRIPTION_CREATE = "PRESCRIPTION_CREATE";
    public static final String PRESCRIPTION_LIST_CREATE = "PRESCRIPTION_LIST_CREATE";
    public static final String PRESCRIPTION_EXECUTE = "PRESCRIPTION_EXECUTE";
    public static final String PRESCRIPTION_ACTUAL_TIME_EDIT = "PRESCRIPTION_ACTUAL_TIME_EDIT";
    public static final String VITALS_ENTER = "VITALS_ENTER";
    public static final String PATIENT_VIEW = "PATIENT_VIEW";
    public static final String SCALE_APACHE_SOFA = "SCALE_APACHE_SOFA";
    public static final String SCALE_CAMICU_BRADEN_RASS = "SCALE_CAMICU_BRADEN_RASS";

    // Administration
    public static final String AUDIT_ACCESS = "AUDIT_ACCESS";
    public static final String AUDIT_SECURITY_ACCESS = "AUDIT_SECURITY_ACCESS";
    public static final String AUDITOR_VIEW = "AUDITOR_VIEW";

    // Prosthetics manufacturing
    public static final String PROSTHETICS_DASHBOARD = "PROSTHETICS_DASHBOARD";
    public static final String PROSTHETICS_INSTANCE_CREATE = "PROSTHETICS_INSTANCE_CREATE";
    public static final String PROSTHETICS_STEP_COMPLETE = "PROSTHETICS_STEP_COMPLETE";
    public static final String PROSTHETICS_PAUSE_RESUME = "PROSTHETICS_PAUSE_RESUME";
    public static final String PROSTHETICS_TEMPLATE_MANAGE = "PROSTHETICS_TEMPLATE_MANAGE";
    public static final String PROSTHETICS_ORDER_MANAGE = "PROSTHETICS_ORDER_MANAGE";
    public static final String PROSTHETICS_INSTANCE_DELEGATE = "PROSTHETICS_INSTANCE_DELEGATE";
    public static final String PROSTHETICS_INSTANCE_RECEIVE = "PROSTHETICS_INSTANCE_RECEIVE";
    public static final String PROSTHETICS_INSTANCE_FORCE_DELEGATE = "PROSTHETICS_INSTANCE_FORCE_DELEGATE";

    // Production monitoring (read-scoped dashboard codes, epic #271)
    public static final String PROSTHETICS_PRODUCTION_VIEW = "PROSTHETICS_PRODUCTION_VIEW";
    public static final String PROSTHETICS_PRODUCTION_VIEW_ALL = "PROSTHETICS_PRODUCTION_VIEW_ALL";
    public static final String PROSTHETICS_PRODUCTION_PATIENT_VIEW = "PROSTHETICS_PRODUCTION_PATIENT_VIEW";
    public static final String PROSTHETICS_PRODUCTION_QUALITY_VIEW = "PROSTHETICS_PRODUCTION_QUALITY_VIEW";

    // Module navigation (routing between sub-applications)
    public static final String MODULE_ICU_ACCESS = "MODULE_ICU_ACCESS";
    public static final String MODULE_MEDICATION_ACCESS = "MODULE_MEDICATION_ACCESS";
    public static final String MODULE_PROSTHETICS_ACCESS = "MODULE_PROSTHETICS_ACCESS";
    public static final String MODULE_ADMIN_ACCESS = "MODULE_ADMIN_ACCESS";
    public static final String MODULE_HANDOVER_ACCESS = "MODULE_HANDOVER_ACCESS";

    // Shift handover (Передача зміни)
    public static final String HANDOVER_VIEW = "HANDOVER_VIEW";
    public static final String HANDOVER_SUBMIT_ACCEPT = "HANDOVER_SUBMIT_ACCEPT";

    // Equipment checks (branch feature-equipment-checks, epic #519)
    public static final String EQUIPMENT_MANAGE = "EQUIPMENT_MANAGE";
    public static final String EQUIPMENT_CHECK = "EQUIPMENT_CHECK";
    public static final String EQUIPMENT_CORRECT = "EQUIPMENT_CORRECT";
    public static final String EQUIPMENT_HISTORY = "EQUIPMENT_HISTORY";

    private static final Set<String> EQUIPMENT_CODES = Set.of(
            EQUIPMENT_MANAGE, EQUIPMENT_CHECK, EQUIPMENT_CORRECT, EQUIPMENT_HISTORY);

    /** Whether the code belongs to the equipment feature. */
    public static boolean isEquipment(String code) {
        return code != null && EQUIPMENT_CODES.contains(code);
    }

    /** Immutable set of the four equipment codes. */
    public static Set<String> equipmentCodes() {
        return EQUIPMENT_CODES;
    }
}
