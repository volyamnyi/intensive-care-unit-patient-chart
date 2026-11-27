package com.superhumans.shifthandover.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Pure authorization rule. Grants must come from trusted server persistence,
 * never from a confirmation request. Does not replace transaction/freshness guards.
 */
public final class AdministrativeConfirmationPolicy {
    private AdministrativeConfirmationPolicy() {}

    public enum Role {
        ADMINISTRATOR, HEAD_OF_DEPARTMENT, OTHER
    }

    /** Explicit per-person, per-department grant; revocation is immediate on recheck. */
    public record Grant(long userId, UUID departmentId, Instant validFrom,
            Instant validUntil, boolean revoked) {
        public Grant {
            Objects.requireNonNull(departmentId, "departmentId");
            Objects.requireNonNull(validFrom, "validFrom");
            Objects.requireNonNull(validUntil, "validUntil");
            if (userId <= 0 || !validUntil.isAfter(validFrom)) {
                throw new IllegalArgumentException("Invalid administrative grant");
            }
        }
    }

    /**
     * Same actor may confirm both sides under the agreed exception. This rule
     * deliberately does not accept an outgoing/incoming actor inequality check.
     */
    public static boolean permits(long actorId, Role role, UUID departmentId,
            UUID headDepartmentId, Grant grant, Instant now) {
        if (actorId <= 0 || role == null || departmentId == null || grant == null
                || now == null || grant.revoked() || grant.userId() != actorId
                || !departmentId.equals(grant.departmentId())
                || now.isBefore(grant.validFrom()) || !now.isBefore(grant.validUntil())) {
            return false;
        }
        return role == Role.ADMINISTRATOR
                || (role == Role.HEAD_OF_DEPARTMENT && departmentId.equals(headDepartmentId));
    }
}
