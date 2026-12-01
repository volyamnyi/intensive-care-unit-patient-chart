package com.superhumans.prosthesismanufacturing.dto;

import java.util.UUID;

/** Transferable instance projection: no patient identifiers or step values. */
public record EligibleInstanceResponse(
        UUID id,
        Integer expectedVersion,
        String status,
        String templateName,
        String currentStageName,
        String currentStepName) {
}