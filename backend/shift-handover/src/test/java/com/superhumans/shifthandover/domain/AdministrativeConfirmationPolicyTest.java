package com.superhumans.shifthandover.domain;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AdministrativeConfirmationPolicyTest {
    private final UUID department = UUID.randomUUID();
    private final Instant start = Instant.parse("2026-11-27T06:00:00Z");
    private final Instant end = start.plusSeconds(3600);
    private final AdministrativeConfirmationPolicy.Grant grant =
            new AdministrativeConfirmationPolicy.Grant(1, department, start, end, false);

    @Test
    void roleAloneNeverGrantsAuthority() {
        for (var role : AdministrativeConfirmationPolicy.Role.values()) {
            assertFalse(AdministrativeConfirmationPolicy.permits(
                    1, role, department, department, null, start));
        }
    }

    @Test
    void explicitGrantAllowsAdministratorAndHeadOnlyInTheirScope() {
        assertTrue(allowed(AdministrativeConfirmationPolicy.Role.ADMINISTRATOR, null, start));
        assertTrue(allowed(AdministrativeConfirmationPolicy.Role.HEAD_OF_DEPARTMENT, department, start));
        assertFalse(allowed(AdministrativeConfirmationPolicy.Role.HEAD_OF_DEPARTMENT, UUID.randomUUID(), start));
        assertFalse(allowed(AdministrativeConfirmationPolicy.Role.OTHER, department, start));
        assertFalse(AdministrativeConfirmationPolicy.permits(2,
                AdministrativeConfirmationPolicy.Role.ADMINISTRATOR, department, null, grant, start));
        assertFalse(AdministrativeConfirmationPolicy.permits(1,
                AdministrativeConfirmationPolicy.Role.ADMINISTRATOR, UUID.randomUUID(), null, grant, start));
    }

    @Test
    void expirationAndRevocationFailClosed() {
        assertFalse(allowed(AdministrativeConfirmationPolicy.Role.ADMINISTRATOR, null, start.minusNanos(1)));
        assertFalse(allowed(AdministrativeConfirmationPolicy.Role.ADMINISTRATOR, null, end));
        var revoked = new AdministrativeConfirmationPolicy.Grant(1, department, start, end, true);
        assertFalse(AdministrativeConfirmationPolicy.permits(1,
                AdministrativeConfirmationPolicy.Role.ADMINISTRATOR, department, null, revoked, start));
        assertFalse(AdministrativeConfirmationPolicy.permits(1, null, department, null, grant, start));
    }

    @Test
    void malformedGrantIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new AdministrativeConfirmationPolicy.Grant(0, department, start, end, false));
        assertThrows(IllegalArgumentException.class,
                () -> new AdministrativeConfirmationPolicy.Grant(1, department, end, start, false));
    }

    private boolean allowed(AdministrativeConfirmationPolicy.Role role, UUID headDepartment, Instant at) {
        return AdministrativeConfirmationPolicy.permits(1, role, department, headDepartment, grant, at);
    }
}
