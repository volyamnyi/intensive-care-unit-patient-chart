package com.superhumans.prosthesismanufacturing.entity;

public enum ElementType {
    CHECKBOX,
    TEXT_INPUT,
    TEXTAREA,
    NUMERIC_INPUT,
    DROPDOWN,
    RADIO,
    DATE_PICKER,
    FILE_UPLOAD,
    IMAGE_UPLOAD,
    SIGNATURE_CAPTURE,
    /** Read-only informational text rendered inside a step (e.g. a B-TR service notice). */
    STEP_MESSAGE,
    /**
     * Read-only external document link rendered inside a step (#494 follow-up):
     * {@code label} is the button text, {@code placeholder} holds the URL.
     * Nothing is rendered while the URL is blank — the referenced document may
     * still be in preparation.
     */
    DOCUMENT_LINK
}
