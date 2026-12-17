package com.superhumans.equipment;

/**
 * Machine-readable error codes for the equipment module. The recipients code
 * is agreed with the UI contract; it is used by the recipients command when
 * that operation is wired (epic #519).
 */
public final class EquipmentErrorCodes {

    public static final String RECIPIENTS_INVALID = "EQUIPMENT_RECIPIENTS_INVALID";

    private EquipmentErrorCodes() {
    }
}