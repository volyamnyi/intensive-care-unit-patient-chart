package com.superhumans.shifthandover.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable evidence for one administrative side, never a doctor's personal
 * signature. Persistence and mandatory audit must commit together at the service boundary.
 */
public record AdministrativeConfirmation(UUID handoverId, int revision, Side side,
        long actorId, AdministrativeConfirmationPolicy.Role actorRole, long replacedDoctorId,
        String reason, Instant confirmedAt) {
    public enum Side {
        OUTGOING, INCOMING
    }

    public AdministrativeConfirmation {
        Objects.requireNonNull(handoverId, "handoverId");
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(actorRole, "actorRole");
        Objects.requireNonNull(confirmedAt, "confirmedAt");
        reason = Objects.requireNonNull(reason, "reason").trim();
        if (revision < 1 || actorId <= 0 || replacedDoctorId <= 0
                || actorRole == AdministrativeConfirmationPolicy.Role.OTHER
                || reason.isEmpty() || reason.length() > 500) {
            throw new IllegalArgumentException("Invalid administrative confirmation evidence");
        }
    }
}
