package com.superhumans.shifthandover.domain;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AdministrativeConfirmationTest {
    @Test
    void sameRealAdministratorCanBeRecordedForBothDistinctSides() {
        var id = UUID.randomUUID();
        var at = Instant.parse("2026-11-27T06:00:00Z");
        var outgoing = new AdministrativeConfirmation(id, 1,
                AdministrativeConfirmation.Side.OUTGOING, 10,
                AdministrativeConfirmationPolicy.Role.ADMINISTRATOR, 20, " Причина ", at);
        var incoming = new AdministrativeConfirmation(id, 1,
                AdministrativeConfirmation.Side.INCOMING, 10,
                AdministrativeConfirmationPolicy.Role.ADMINISTRATOR, 30, "Причина", at);
        assertEquals(outgoing.actorId(), incoming.actorId());
        assertNotEquals(outgoing.side(), incoming.side());
        assertEquals(20, outgoing.replacedDoctorId());
        assertEquals(30, incoming.replacedDoctorId());
        assertEquals("Причина", outgoing.reason());
        assertEquals(AdministrativeConfirmationPolicy.Role.ADMINISTRATOR, outgoing.actorRole());
    }

    @Test
    void reasonAndEvidenceAreMandatoryAndBounded() {
        for (String reason : new String[] {" ", "x".repeat(501)}) {
            assertThrows(IllegalArgumentException.class, () -> new AdministrativeConfirmation(
                    UUID.randomUUID(), 1, AdministrativeConfirmation.Side.INCOMING, 1,
                    AdministrativeConfirmationPolicy.Role.HEAD_OF_DEPARTMENT, 2, reason, Instant.now()));
        }
        assertThrows(IllegalArgumentException.class, () -> new AdministrativeConfirmation(
                UUID.randomUUID(), 0, AdministrativeConfirmation.Side.INCOMING, 1,
                AdministrativeConfirmationPolicy.Role.OTHER, 2, "Reason", Instant.now()));
    }
}
