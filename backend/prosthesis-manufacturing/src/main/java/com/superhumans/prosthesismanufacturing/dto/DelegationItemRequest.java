package com.superhumans.prosthesismanufacturing.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** One instance in a delegation offer (decision 2026-12-01). */
public record DelegationItemRequest(
        @NotNull UUID instanceId,
        @NotNull @Min(0) Integer expectedVersion) {
}