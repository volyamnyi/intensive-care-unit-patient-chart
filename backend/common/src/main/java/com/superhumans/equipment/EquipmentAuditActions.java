package com.superhumans.equipment;

/**
 * Proposed {@code platform.equipment.*} action names for the eight equipment
 * commands. The catalog entries, route registry and tests are added together
 * with the corresponding controller operation (epic #519, EQ-05 rule), not
 * before it.
 */
public final class EquipmentAuditActions {

    public static final String ACCESS_CHANGE = "platform.equipment.access.change";
    public static final String CHECK_CREATE = "platform.equipment.check.create";
    public static final String CHECK_HISTORY = "platform.equipment.check.history.view";
    public static final String REPORT_VIEW = "platform.equipment.report.view";
    public static final String NOTIFICATION_PREVIEW = "platform.equipment.notifications.preview";
    public static final String CHECK_CORRECT = "platform.equipment.check.correct";
    public static final String INVENTORY_CHANGE = "platform.equipment.inventory.change";
    public static final String INVENTORY_RETIRE = "platform.equipment.inventory.retire";
    public static final String SCHEDULE_CHANGE = "platform.equipment.schedule.change";
    public static final String RECIPIENTS_CHANGE = "platform.equipment.recipients.change";
    public static final String NOTIFICATION_TEST = "platform.equipment.notification.test";

    private EquipmentAuditActions() {
    }
}