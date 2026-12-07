package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.superhumans.audit.AuditActionCatalog;
import com.superhumans.audit.AuditActionDefinition;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.AuditEventFactory;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Canonical shape of the first handover action; it must stay identifier-only. */
class HandoverAuditTest {

    private static final Instant NOW = Instant.parse("2026-12-01T07:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final List<AuditEvent> events = new ArrayList<>();
    private final HandoverAudit audit = new HandoverAudit(new AuditEventFactory(), events::add, clock);
    private final HandoverService.Actor doctor = new HandoverService.Actor(42, "DOCTOR");

    @Test
    void dutyConfirmationMatchesItsCatalogDefinition() {
        UUID department = UUID.randomUUID();
        UUID evidence = UUID.randomUUID();
        audit.dutyConfirmed(doctor, department, LocalDate.of(2026, 12, 1), "OUTGOING", evidence);

        AuditActionDefinition definition = AuditActionCatalog.require("handover.duty.confirm");
        AuditEvent event = events.getFirst();
        assertEquals(definition.module(), event.module());
        assertEquals(definition.area(), event.functionalArea());
        assertEquals(definition.actionType(), event.actionType());
        assertEquals(definition.eventClass(), event.eventClass());
        assertEquals(NOW, event.occurredAt());
        assertEquals("42", event.actor().id());
        assertTrue(event.actor().login() == null && event.actor().displayName() == null,
                "No directory snapshot or personal name is copied into the event");
        assertEquals(department.toString(), event.target().entityId());
        assertEquals(evidence.toString(), event.relatedEntities().getFirst().entityId());
    }

    @Test
    void incompleteFactIdentityIsRejectedBeforeAnyWrite() {
        assertThrows(IllegalArgumentException.class, () -> audit.dutyConfirmed(doctor, null,
                LocalDate.of(2026, 12, 1), "OUTGOING", UUID.randomUUID()));
        assertThrows(IllegalArgumentException.class, () -> audit.dutyConfirmed(doctor, UUID.randomUUID(),
                null, "OUTGOING", UUID.randomUUID()));
        assertThrows(IllegalArgumentException.class, () -> audit.dutyConfirmed(doctor, UUID.randomUUID(),
                LocalDate.of(2026, 12, 1), "OUTGOING", null));
        assertTrue(events.isEmpty());
    }
}