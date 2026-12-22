package com.superhumans.prosthesismanufacturing.entity;

public enum PauseCategory {
    OPERATIVE_INTERVENTION,
    VLC_PASSING,
    WENT_ABROAD,
    REAMPUTATION,
    FAMILY_CIRCUMSTANCES,
    MEDICAL_CONTRAINDICATIONS,
    PROSTHETIST_ABSENCE,
    OTHER;

    public boolean allowedFor(String templateName) {
        boolean upper = "TP-UL-01".equals(templateName) || "TP-UL-02".equals(templateName);
        return switch (this) {
            case VLC_PASSING -> true;
            case OPERATIVE_INTERVENTION, WENT_ABROAD, REAMPUTATION -> !upper;
            case FAMILY_CIRCUMSTANCES, MEDICAL_CONTRAINDICATIONS, PROSTHETIST_ABSENCE, OTHER -> upper;
        };
    }
}
