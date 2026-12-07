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

/**
 * Canonical shape of every handover action (issue #516). The phase records the
 * writer/formation coverage: each catalog code yields exactly one valid event and
 * the payload stays identifier-only. Service-level command coverage arrives with
 * the emission phase.
 */
class HandoverAuditTest {

    private static final Instant NOW = Instant.parse("2026-12-01T07:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final List<AuditEvent> events = new ArrayList<>();
    private final HandoverAudit audit = new HandoverAudit(new AuditEventFactory(), events::add, clock);
    private final HandoverService.Actor doctor = new HandoverService.Actor(42, "DOCTOR");

    @Test
    void everyCatalogHandoverActionFormsOneValidEvent() {
        List<AuditActionDefinition> definitions = AuditActionCatalog.forModule("handover");
        assertEquals(33, definitions.size());

        for (AuditActionDefinition definition : definitions) {
            audit.append(definition.code(), doctor,
                    new AuditEvent.AuditTarget("Handover", UUID.randomUUID().toString(), null), List.of());
        }

        assertEquals(definitions.size(), events.size());
        for (int index = 0; index < definitions.size(); index++) {
            AuditActionDefinition definition = definitions.get(index);
            AuditEvent event = events.get(index);
            assertEquals(definition.module(), event.module(), definition.code());
            assertEquals(definition.area(), event.functionalArea(), definition.code());
            assertEquals(definition.actionType(), event.actionType(), definition.code());
            assertEquals(definition.eventClass(), event.eventClass(), definition.code());
            assertEquals(definition.criticality(), event.criticality(), definition.code());
            assertEquals("42", event.actor().id());
            assertEquals(com.superhumans.audit.AuditEvent.ActorType.USER, event.actor().type());
            assertTrue(event.changes().isEmpty(), "identifier-only payload for " + definition.code());
            assertTrue(event.metadata().isEmpty(), "identifier-only payload for " + definition.code());
        }
    }

    @Test
    void dutyConfirmationIsTraceableToTheLocalAppendOnlyFact() {
        UUID department = UUID.randomUUID();
        UUID evidence = UUID.randomUUID();
        audit.dutyConfirmed(doctor, department, LocalDate.of(2026, 12, 1), "OUTGOING", evidence);

        AuditEvent event = events.getFirst();
        assertEquals("handover.duty.confirm", event.action());
        assertEquals(NOW, event.occurredAt());
        assertEquals(department.toString(), event.target().entityId());
        assertEquals("2026-12-01/OUTGOING", event.target().businessKey());
        assertEquals(evidence.toString(), event.relatedEntities().getFirst().entityId());
        assertTrue(event.actor().login() == null && event.actor().displayName() == null,
                "No directory snapshot or personal name is copied into the event");
    }

    @Test
    void otherModulesCannotBeRecordedThroughTheHandoverWriter() {
        assertThrows(IllegalArgumentException.class, () -> audit.append("platform.auth.session.login", doctor,
                new AuditEvent.AuditTarget("Handover", UUID.randomUUID().toString(), null), List.of()));
        assertThrows(IllegalArgumentException.class, () -> audit.append("handover.unknown.action", doctor,
                new AuditEvent.AuditTarget("Handover", UUID.randomUUID().toString(), null), List.of()));
        assertTrue(events.isEmpty());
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