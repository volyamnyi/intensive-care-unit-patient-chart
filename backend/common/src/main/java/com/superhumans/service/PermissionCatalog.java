package com.superhumans.service;

import com.superhumans.entity.core.PermissionCodes;
import com.superhumans.entity.core.UserRole;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Catalog of application permissions (operations) and the default role-permission
 * matrix. The catalog is the single source of truth for permission codes: the
 * Liquibase seed SQL mirrors these definitions, and {@link PermissionService}
 * re-seeds the database from this catalog whenever the {@code permissions} table
 * is empty (fresh install). Runtime grants are managed by the administrator
 * through the admin UI and persisted in {@code role_permissions}.
 */
public final class PermissionCatalog {

    private PermissionCatalog() {
    }

    // Clinical operations
    // Canonical values live in PermissionCodes (#427 item 2); these stay as
    // aliases so existing PermissionCatalog.X references keep compiling.
    public static final String EPISODE_CREATE = PermissionCodes.EPISODE_CREATE;
    public static final String CLINICAL_DAY_CREATE = PermissionCodes.CLINICAL_DAY_CREATE;
    public static final String SIGN_NURSE = PermissionCodes.SIGN_NURSE;
    public static final String SIGN_DOCTOR = PermissionCodes.SIGN_DOCTOR;
    public static final String REOPEN_DAY = PermissionCodes.REOPEN_DAY;
    public static final String PRESCRIPTION_CREATE = PermissionCodes.PRESCRIPTION_CREATE;
    public static final String PRESCRIPTION_LIST_CREATE = PermissionCodes.PRESCRIPTION_LIST_CREATE;
    public static final String PRESCRIPTION_EXECUTE = PermissionCodes.PRESCRIPTION_EXECUTE;
    public static final String PRESCRIPTION_ACTUAL_TIME_EDIT = PermissionCodes.PRESCRIPTION_ACTUAL_TIME_EDIT;
    public static final String VITALS_ENTER = PermissionCodes.VITALS_ENTER;
    public static final String PATIENT_VIEW = PermissionCodes.PATIENT_VIEW;
    public static final String SCALE_APACHE_SOFA = PermissionCodes.SCALE_APACHE_SOFA;
    public static final String SCALE_CAMICU_BRADEN_RASS = PermissionCodes.SCALE_CAMICU_BRADEN_RASS;

    // Administration
    public static final String AUDIT_ACCESS = PermissionCodes.AUDIT_ACCESS;
    public static final String AUDIT_SECURITY_ACCESS = PermissionCodes.AUDIT_SECURITY_ACCESS;
    public static final String AUDITOR_VIEW = PermissionCodes.AUDITOR_VIEW;

    // Prosthetics manufacturing
    public static final String PROSTHETICS_DASHBOARD = PermissionCodes.PROSTHETICS_DASHBOARD;
    public static final String PROSTHETICS_INSTANCE_CREATE = PermissionCodes.PROSTHETICS_INSTANCE_CREATE;
    public static final String PROSTHETICS_STEP_COMPLETE = PermissionCodes.PROSTHETICS_STEP_COMPLETE;
    public static final String PROSTHETICS_PAUSE_RESUME = PermissionCodes.PROSTHETICS_PAUSE_RESUME;
    public static final String PROSTHETICS_TEMPLATE_MANAGE = PermissionCodes.PROSTHETICS_TEMPLATE_MANAGE;
    public static final String PROSTHETICS_ORDER_MANAGE = PermissionCodes.PROSTHETICS_ORDER_MANAGE;
    public static final String PROSTHETICS_INSTANCE_DELEGATE =
            PermissionCodes.PROSTHETICS_INSTANCE_DELEGATE;
    public static final String PROSTHETICS_INSTANCE_RECEIVE =
            PermissionCodes.PROSTHETICS_INSTANCE_RECEIVE;
    public static final String PROSTHETICS_INSTANCE_FORCE_DELEGATE =
            PermissionCodes.PROSTHETICS_INSTANCE_FORCE_DELEGATE;

    // Production monitoring (read-scoped dashboard codes, epic #271)
    public static final String PROSTHETICS_PRODUCTION_VIEW = PermissionCodes.PROSTHETICS_PRODUCTION_VIEW;
    public static final String PROSTHETICS_PRODUCTION_VIEW_ALL = PermissionCodes.PROSTHETICS_PRODUCTION_VIEW_ALL;
    public static final String PROSTHETICS_PRODUCTION_PATIENT_VIEW =
            PermissionCodes.PROSTHETICS_PRODUCTION_PATIENT_VIEW;
    public static final String PROSTHETICS_PRODUCTION_QUALITY_VIEW =
            PermissionCodes.PROSTHETICS_PRODUCTION_QUALITY_VIEW;

    // Module navigation (routing between sub-applications)
    public static final String MODULE_ICU_ACCESS = PermissionCodes.MODULE_ICU_ACCESS;
    public static final String MODULE_MEDICATION_ACCESS = PermissionCodes.MODULE_MEDICATION_ACCESS;
    public static final String MODULE_PROSTHETICS_ACCESS = PermissionCodes.MODULE_PROSTHETICS_ACCESS;
    public static final String MODULE_ADMIN_ACCESS = PermissionCodes.MODULE_ADMIN_ACCESS;
    public static final String MODULE_HANDOVER_ACCESS = PermissionCodes.MODULE_HANDOVER_ACCESS;

    // Shift handover (Передача зміни)
    public static final String HANDOVER_VIEW = PermissionCodes.HANDOVER_VIEW;
    public static final String HANDOVER_CREATE = PermissionCodes.HANDOVER_CREATE;
    public static final String HANDOVER_SUBMIT_ACCEPT = PermissionCodes.HANDOVER_SUBMIT_ACCEPT;
    public static final String HANDOVER_DEPARTMENT_MANAGE = PermissionCodes.HANDOVER_DEPARTMENT_MANAGE;
    public static final String HANDOVER_MEMBER_MANAGE = PermissionCodes.HANDOVER_MEMBER_MANAGE;
    public static final String HANDOVER_HUDDLE_REPORT = PermissionCodes.HANDOVER_HUDDLE_REPORT;

    /** A single permission definition shown in the admin matrix UI. */
    public record Def(String code, String label, String description, String category) {
    }

    private static final String CLINICAL = "Клінічні операції";
    private static final String ADMINISTRATION = "Адміністрування";
    private static final String PROSTHETICS = "Протезування";
    private static final String MODULES = "Модулі";
    private static final String HANDOVER = "Передача зміни";

    private static final List<Def> DEFINITIONS = List.of(
            new Def(EPISODE_CREATE, "Створення епізоду",
                    "Створення нового епізоду (карти інтенсивної терапії)", CLINICAL),
            new Def(CLINICAL_DAY_CREATE, "Створення клінічного дня",
                    "Створення нового клінічного дня для епізоду", CLINICAL),
            new Def(SIGN_NURSE, "Підпис медсестрою",
                    "Підписання клінічного дня на етапі медсестри", CLINICAL),
            new Def(SIGN_DOCTOR, "Підпис лікарем",
                    "Підписання клінічного дня на етапі лікаря", CLINICAL),
            new Def(REOPEN_DAY, "Перевідкриття дня",
                    "Перевідкриття підписаного клінічного дня", CLINICAL),
            new Def(PRESCRIPTION_CREATE, "Створення призначень",
                    "Планування призначень: додавання позицій у листок, планування та скасування доз", CLINICAL),
            new Def(PRESCRIPTION_LIST_CREATE, "Створення листка лікарських призначень",
                    "Створення нового листка лікарських призначень (екземпляра) для пацієнта", CLINICAL),
            new Def(PRESCRIPTION_EXECUTE, "Виконання призначень",
                    "Виконання та завершення призначень медсестрою", CLINICAL),
            new Def(PRESCRIPTION_ACTUAL_TIME_EDIT, "Коригування фактичного часу виконання призначення",
                    "Коригування фактичного часу виконання призначення у листку лікарських призначень", CLINICAL),
            new Def(VITALS_ENTER, "Введення показників",
                    "Введення та редагування показників пацієнта (vital signs)", CLINICAL),
            new Def(PATIENT_VIEW, "Перегляд даних пацієнта",
                    "Перегляд даних пацієнта та клінічної документації (read-only)", CLINICAL),
            new Def(SCALE_APACHE_SOFA, "Шкали APACHE II / SOFA",
                    "Створення результатів клінічних шкал APACHE II та SOFA", CLINICAL),
            new Def(SCALE_CAMICU_BRADEN_RASS, "Шкали CAM-ICU / Браден / RASS",
                    "Створення результатів клінічних шкал CAM-ICU, Браден, RASS", CLINICAL),
            new Def(AUDIT_ACCESS, "Журнал аудиту",
                    "Перегляд журналу аудиту", ADMINISTRATION),
            new Def(AUDIT_SECURITY_ACCESS, "Журнал безпекових подій",
                    "Перегляд безпекових подій аудиту (окремо від бізнес-журналу)", ADMINISTRATION),
            new Def(AUDITOR_VIEW, "Read-only доступ аудитора",
                    "Службовий read-only доступ ролі AUDITOR", ADMINISTRATION),
            new Def(PROSTHETICS_DASHBOARD, "Дашборд протезування",
                    "Перегляд власних процесів протезування та довідників", PROSTHETICS),
            new Def(PROSTHETICS_INSTANCE_CREATE, "Створення процесу",
                    "Створення процесу виготовлення протеза (Wizard)", PROSTHETICS),
            new Def(PROSTHETICS_STEP_COMPLETE, "Виконання кроків",
                    "Заповнення та завершення кроків процесу, завантаження файлів", PROSTHETICS),
            new Def(PROSTHETICS_PAUSE_RESUME, "Пауза / відновлення",
                    "Призупинення та відновлення процесу", PROSTHETICS),
            new Def(PROSTHETICS_TEMPLATE_MANAGE, "Керування шаблонами",
                    "Створення та редагування шаблонів технологічних процесів", PROSTHETICS),
            new Def(PROSTHETICS_ORDER_MANAGE, "Пацієнти та замовлення",
                    "Створення пацієнтів і замовлень протезування", PROSTHETICS),
            new Def(PROSTHETICS_PRODUCTION_VIEW, "Моніторинг виробництва",
                    "Доступ до сторінки моніторингу виробництва протезів", PROSTHETICS),
            new Def(PROSTHETICS_PRODUCTION_VIEW_ALL, "Виробництво всіх протезистів",
                    "Перегляд виробів усіх протезистів, навантаження команди та аналітики", PROSTHETICS),
            new Def(PROSTHETICS_PRODUCTION_PATIENT_VIEW, "Дані пацієнта у виробництві",
                    "Перегляд персональних даних пацієнта та документів у моніторингу виробництва", PROSTHETICS),
            new Def(PROSTHETICS_PRODUCTION_QUALITY_VIEW, "Якість виробництва",
                    "Перегляд браків, доопрацювань та провалених процесів", PROSTHETICS),
            new Def(PROSTHETICS_INSTANCE_DELEGATE, "Може робити делегування процесу протезування",
                    "Створення заявки на передачу власного відкритого процесу протезування", PROSTHETICS),
            new Def(PROSTHETICS_INSTANCE_RECEIVE, "Може приймати делегування процесу протезування",
                    "Приймання або відхилення заявки на передачу процесу протезування", PROSTHETICS),
            new Def(PROSTHETICS_INSTANCE_FORCE_DELEGATE,
                    "Може примусово перепризначати процес протезування",
                    "Створення заявки на примусову передачу чужого відкритого процесу", PROSTHETICS),
            new Def(MODULE_ICU_ACCESS, "Модуль: Карта інтенсивної терапії",
                    "Навігація до модуля карти інтенсивної терапії (лікар / медсестра)", MODULES),
            new Def(MODULE_MEDICATION_ACCESS, "Модуль: Листок лікарських призначень",
                    "Навігація до модуля листка лікарських призначень", MODULES),
            new Def(MODULE_PROSTHETICS_ACCESS, "Модуль: Виробництво протезів",
                    "Навігація до модуля виробництва протезів (перегляд процесів)", MODULES),
            new Def(MODULE_ADMIN_ACCESS, "Модуль: Адміністрування",
                    "Навігація до адміністративної панелі", MODULES),
            new Def(MODULE_HANDOVER_ACCESS, "Модуль: Передача зміни",
                    "Навігація до модуля передачі зміни", MODULES),
            new Def(HANDOVER_VIEW, "Перегляд передачі зміни",
                    "Перегляд передач і клінічного змісту модуля", HANDOVER),
            new Def(HANDOVER_CREATE, "Створення передачі",
                    "Створення та редагування передачі зміни", HANDOVER),
            new Def(HANDOVER_SUBMIT_ACCEPT, "Здача та прийняття",
                    "Здача та прийняття передачі зміни", HANDOVER),
            new Def(HANDOVER_DEPARTMENT_MANAGE, "Керування відділенням",
                    "Реєстрація та перейменування відділення з MIS-id у модулі передачі", HANDOVER),
            new Def(HANDOVER_MEMBER_MANAGE, "Призначення лікарів",
                    "Призначення та відкликання лікарів у відділенні передачі", HANDOVER),
            new Def(HANDOVER_HUDDLE_REPORT, "Нарада (звіт медсестри)",
                    "Внесення показників наради медсестрою", HANDOVER));

    /**
     * Default role-permission matrix, aligned with the approved access table.
     * Grant rows are seeded on fresh installs; administrators may change them
     * at runtime through the admin interface.
     */
    private static final Map<UserRole, Set<String>> DEFAULT_MATRIX = Map.ofEntries(
            Map.entry(UserRole.DOCTOR, Set.of(
                    EPISODE_CREATE, CLINICAL_DAY_CREATE, SIGN_DOCTOR,
                    PRESCRIPTION_CREATE, PRESCRIPTION_LIST_CREATE, PRESCRIPTION_ACTUAL_TIME_EDIT, PATIENT_VIEW,
                    SCALE_APACHE_SOFA, SCALE_CAMICU_BRADEN_RASS,
                    MODULE_ICU_ACCESS, MODULE_MEDICATION_ACCESS,
                    HANDOVER_VIEW, HANDOVER_CREATE, HANDOVER_SUBMIT_ACCEPT, MODULE_HANDOVER_ACCESS)),
            Map.entry(UserRole.NURSE, Set.of(
                    SIGN_NURSE, PRESCRIPTION_EXECUTE, VITALS_ENTER,
                    PATIENT_VIEW, SCALE_CAMICU_BRADEN_RASS,
                    MODULE_ICU_ACCESS, MODULE_MEDICATION_ACCESS,
                    HANDOVER_HUDDLE_REPORT, MODULE_HANDOVER_ACCESS)),
            Map.entry(UserRole.HEAD_OF_DEPARTMENT, Set.of(
                    EPISODE_CREATE, CLINICAL_DAY_CREATE, SIGN_DOCTOR, REOPEN_DAY,
                    PRESCRIPTION_CREATE, PRESCRIPTION_LIST_CREATE, PRESCRIPTION_ACTUAL_TIME_EDIT, PATIENT_VIEW,
                    SCALE_APACHE_SOFA, SCALE_CAMICU_BRADEN_RASS,
                    MODULE_ICU_ACCESS, MODULE_MEDICATION_ACCESS,
                    PROSTHETICS_PRODUCTION_VIEW, PROSTHETICS_PRODUCTION_VIEW_ALL,
                    HANDOVER_VIEW, HANDOVER_CREATE, HANDOVER_SUBMIT_ACCEPT,
                    HANDOVER_DEPARTMENT_MANAGE, HANDOVER_MEMBER_MANAGE, MODULE_HANDOVER_ACCESS)),
            Map.entry(UserRole.ADMINISTRATOR, Set.of(
                    PATIENT_VIEW, AUDIT_ACCESS, MODULE_ADMIN_ACCESS,
                    HANDOVER_VIEW, HANDOVER_CREATE, HANDOVER_SUBMIT_ACCEPT,
                    HANDOVER_DEPARTMENT_MANAGE, HANDOVER_MEMBER_MANAGE,
                    HANDOVER_HUDDLE_REPORT, MODULE_HANDOVER_ACCESS)),
            Map.entry(UserRole.AUDITOR, Set.of(
                    AUDIT_SECURITY_ACCESS, AUDITOR_VIEW, MODULE_ADMIN_ACCESS)),
            Map.entry(UserRole.ADJACENT_SPECIALIST, Set.of(
                    PATIENT_VIEW)),
Map.entry(UserRole.PROSTHETIST, Set.of(
                PROSTHETICS_DASHBOARD, PROSTHETICS_INSTANCE_CREATE,
                PROSTHETICS_STEP_COMPLETE, PROSTHETICS_PAUSE_RESUME,
                PROSTHETICS_ORDER_MANAGE,
                MODULE_PROSTHETICS_ACCESS,
                PROSTHETICS_PRODUCTION_VIEW, PROSTHETICS_PRODUCTION_QUALITY_VIEW)),
            Map.entry(UserRole.PROSTHETICS_ADMINISTRATOR, Set.of(
                    PROSTHETICS_DASHBOARD, PROSTHETICS_INSTANCE_CREATE,
                    PROSTHETICS_STEP_COMPLETE, PROSTHETICS_PAUSE_RESUME,
                    PROSTHETICS_TEMPLATE_MANAGE,
                    PROSTHETICS_ORDER_MANAGE, MODULE_PROSTHETICS_ACCESS,
                    PROSTHETICS_PRODUCTION_VIEW, PROSTHETICS_PRODUCTION_VIEW_ALL,
                    PROSTHETICS_PRODUCTION_PATIENT_VIEW, PROSTHETICS_PRODUCTION_QUALITY_VIEW)),
            // First-login directory role: authenticated with zero permissions (decision D4).
            Map.entry(UserRole.GUEST, Set.of()));

    public static List<Def> definitions() {
        return DEFINITIONS;
    }

    public static Map<UserRole, Set<String>> defaultMatrix() {
        return DEFAULT_MATRIX;
    }

    /** All permission codes, used by the admin matrix UI and tests. */
    public static Set<String> allCodes() {
        return DEFINITIONS.stream().map(Def::code).collect(Collectors.toUnmodifiableSet());
    }
}
