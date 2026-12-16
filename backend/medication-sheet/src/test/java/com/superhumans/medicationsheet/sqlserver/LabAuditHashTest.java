package com.superhumans.medicationsheet.sqlserver;

import static org.assertj.core.api.Assertions.assertThat;

import com.superhumans.audit.AuditActionDefinition;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.AuditEventSerializer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.ObjectMapper;

/**
 * The serializer digest must survive the PostgreSQL jsonb representation.
 * The standalone verifier compares the stored hash on both sides; this test
 * proves that the hash still describes the event after jsonb round-trip.
 */
@EnabledIfSystemProperty(named = "llp.lab", matches = "true")
class LabAuditHashTest {
    @Test
    void payloadHashSurvivesJsonbRoundTrip() throws Exception {
        String password = System.getenv("LLP_FIXTURE_PASSWORD");
        Assumptions.assumeTrue(password != null && !password.isBlank(),
                "Missing lab fixture credentials");
        AuditEventSerializer serializer = new AuditEventSerializer(new ObjectMapper());
        UUID auditId = UUID.fromString("a0000000-0000-0000-0000-0000000000aa");
        UUID targetId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        AuditEvent event = event(auditId, targetId);
        String payload = serializer.serialize(event);
        String hash = serializer.sha256(event);

        try (Connection source = DriverManager.getConnection(
                "jdbc:postgresql://127.0.0.1:15433/llp_fixture", "llp_fixture", password)) {
            source.setAutoCommit(false);
            try {
                try (PreparedStatement insert = source.prepareStatement("""
                        INSERT INTO public.audit_outbox(audit_id, payload, payload_hash)
                        VALUES (?::uuid, ?::jsonb, ?)
                        """)) {
                    insert.setString(1, auditId.toString());
                    insert.setString(2, payload);
                    insert.setString(3, hash);
                    assertThat(insert.executeUpdate()).isOne();
                }
                try (PreparedStatement select = source.prepareStatement(
                        "SELECT payload::text FROM public.audit_outbox WHERE audit_id=?::uuid")) {
                    select.setString(1, auditId.toString());
                    try (ResultSet rows = select.executeQuery()) {
                        assertThat(rows.next()).isTrue();
                        String stored = rows.getString(1);
                        assertThat(serializer.sha256(serializer.deserialize(stored))).isEqualTo(hash);
                        assertThat(serializer.sha256(serializer.deserialize(
                                serializer.serialize(event)))).isEqualTo(hash);
                    }
                }
                assertThat(serializer.sha256(event(auditId, UUID.randomUUID()))).isNotEqualTo(hash);
            } finally {
                source.rollback();
            }
        }
    }

    private static AuditEvent event(UUID auditId, UUID targetId) {
        return AuditEvent.builder().auditId(auditId)
                .occurredAt(Instant.parse("2026-03-29T03:30:00.123456Z"))
                .actor(new AuditEvent.AuditActor(AuditEvent.ActorType.USER, "42", "doctor",
                        null, Set.of("DOCTOR"), null, null))
                .eventClass(AuditActionDefinition.EventClass.BUSINESS)
                .module("medication").functionalArea("prescription-list")
                .action("medication.list.create")
                .actionType(AuditActionDefinition.ActionType.CREATE)
                .target(new AuditEvent.AuditTarget("PrescriptionList", targetId.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.WEB_UI).build();
    }
}
