package com.superhumans.shifthandover.service;

import com.superhumans.audit.AuditEvent;
import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Append-only source event ledger. Source redelivery is idempotent; the module is
 * list-scoped and never reads ICU episodes or ICU departments.
 */
public final class HandoverSourceEventService {
    public record SourceEvent(UUID handoverId, UUID prescriptionListId, Long patientId, String source, String eventKey,
            String sourceEventId, long eventVersion, String eventType, Instant eventTime, String authorName,
            String reason, String correlationId, String cancellationOf, String correctionOf, boolean late,
            String status, String payload) {}
    public record SourceEventView(UUID id, String source, String eventKey, String sourceEventId, long eventVersion,
            String eventType, UUID handoverId, UUID prescriptionListId, Instant eventTime, Instant receivedAt,
            String status, boolean late, boolean duplicate) {}

    private final HandoverService core;
    private final HandoverSourceChangeService changes;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final HandoverMaterialityService materiality;
    private final Supplier<HandoverPrescriptionDirectory> prescriptions;
    private final HandoverAudit audit;

    public HandoverSourceEventService(HandoverService core, HandoverSourceChangeService changes,
            JdbcTemplate jdbc, TransactionTemplate tx, Clock clock, HandoverAudit audit) {
        this(core, changes, jdbc, tx, clock, null, () -> null, audit);
    }

    public HandoverSourceEventService(HandoverService core, HandoverSourceChangeService changes,
            JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            HandoverMaterialityService materiality, HandoverAudit audit) {
        this(core, changes, jdbc, tx, clock, materiality, () -> null, audit);
    }

    public HandoverSourceEventService(HandoverService core, HandoverSourceChangeService changes,
            JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            HandoverMaterialityService materiality, Supplier<HandoverPrescriptionDirectory> prescriptions,
            HandoverAudit audit) {
        this.core = core;
        this.changes = changes;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.materiality = materiality;
        this.prescriptions = prescriptions;
        this.audit = audit;
    }

    public SourceEventView ingest(HandoverService.Actor actor, SourceEvent input) {
        validate(input);
        if (input.handoverId() == null) {
            throw new HandoverFailure(400, "VALIDATION_ERROR",
                    "Потрібна явна передача; автоматичне визначення клінічного охоплення не налаштовано.");
        }
        return tx.execute(status -> {
            var handover = core.row(input.handoverId(), true);
            core.access(actor, handover);
            var existing = jdbc.query("SELECT id, source, event_key, source_event_id, event_version, event_type, handover_id, "
                            + "prescription_list_id, event_time, received_at, status, late FROM handover_source_events "
                            + "WHERE source = ? AND event_key = ?",
                    (rs, index) -> new SourceEventView(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getLong(5), rs.getString(6), rs.getObject(7, UUID.class), rs.getObject(8, UUID.class),
                            instant(rs.getTimestamp(9)), rs.getTimestamp(10).toInstant(), rs.getString(11), rs.getBoolean(12), true),
                    input.source().trim(), input.eventKey().trim());
            if (!existing.isEmpty()) {
                var previous = existing.getFirst();
                var original = jdbc.queryForObject("SELECT patient_id, event_time, author_name, reason, correlation_id, "
                                + "cancellation_of, correction_of, payload FROM handover_source_events WHERE id = ?",
                        (rs, index) -> new OriginalEvent((Long) rs.getObject(1), instant(rs.getTimestamp(2)),
                                rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
                                rs.getString(7), rs.getString(8)), previous.id());
                if (!input.handoverId().equals(previous.handoverId())
                        || !Objects.equals(input.prescriptionListId(), previous.prescriptionListId())
                        || !Objects.equals(input.patientId(), original.patientId())
                        || previous.eventVersion() != input.eventVersion()
                        || !previous.eventType().equals(input.eventType().trim())
                        || !Objects.equals(previous.sourceEventId(), input.sourceEventId())
                        || !Objects.equals(original.eventTime(), input.eventTime())
                        || !Objects.equals(original.authorName(), input.authorName())
                        || !Objects.equals(original.reason(), input.reason())
                        || !Objects.equals(original.correlationId(), input.correlationId())
                        || !Objects.equals(original.cancellationOf(), input.cancellationOf())
                        || !Objects.equals(original.correctionOf(), input.correctionOf())
                        || !original.payload().equals(input.payload() == null ? "" : input.payload())
                        || !"REJECTED".equals(previous.status()) && !previous.status().equals(status(input.status()))) {
                    throw new HandoverFailure(409, "IDEMPOTENCY_CONFLICT", "Ключ джерела вже використано.");
                }
                return previous;
            }
            if (input.prescriptionListId() != null) {
                HandoverPrescriptionDirectory directory = prescriptions.get();
                if (directory == null) {
                    throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE",
                            "Джерело листків лікарських призначень недоступне.");
                }
                HandoverPrescriptionDirectory.ListSnapshot list;
                try {
                    list = directory.load(input.prescriptionListId()).orElseThrow(() ->
                            new HandoverFailure(404, "NOT_FOUND", "Листок лікарських призначень не знайдено."));
                } catch (RuntimeException unavailable) {
                    if (unavailable instanceof HandoverFailure failure) {
                        throw failure;
                    }
                    throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE",
                            "Джерело листків лікарських призначень тимчасово недоступне.");
                }
                if (!input.prescriptionListId().equals(list.id())) {
                    throw new HandoverFailure(404, "NOT_FOUND", "Листок лікарських призначень не знайдено.");
                }
                UUID mapped = jdbc.query("SELECT department_id FROM handover_departments WHERE mis_department_id = ?",
                        (rs, index) -> rs.getObject(1, UUID.class), list.departmentId()).stream().findFirst().orElse(null);
                if (mapped == null || !handover.department().equals(mapped)
                        || input.patientId() != null && input.patientId() != list.patientId()) {
                    throw new HandoverFailure(404, "NOT_FOUND",
                            "Листок лікарських призначень не належить відділенню передачі.");
                }
            }
            UUID id = UUID.randomUUID();
            Instant received = clock.instant();
            boolean late = input.late() || input.eventTime() != null && input.eventTime().isBefore(received);
            String eventStatus = status(input.status());
            String policy = materiality == null ? HandoverMaterialityService.RULE_NOT_CONFIGURED
                    : materiality.classify(handover.department(), input.source(), input.eventType());
            jdbc.update("INSERT INTO handover_source_events (id, source, event_key, source_event_id, event_version, event_type, "
                            + "handover_id, prescription_list_id, patient_id, event_time, received_at, author_id, author_name, reason, "
                            + "correlation_id, cancellation_of, correction_of, late, status, payload, created_at, materiality_policy) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", id, input.source().trim(),
                    input.eventKey().trim(), input.sourceEventId(), input.eventVersion(), input.eventType().trim(), handover.id(),
                    input.prescriptionListId(), input.patientId(), timestamp(input.eventTime()), Timestamp.from(received), actor.id(),
                    input.authorName(), input.reason(), input.correlationId(), input.cancellationOf(), input.correctionOf(), late,
                    eventStatus, input.payload() == null ? "" : input.payload(), Timestamp.from(received), policy);
            if (("MATERIAL".equals(policy) || "PLAN_BASELINE".equals(policy))
                    && !"COMPLETED".equals(handover.status())) {
                changes.record(handover.id(), handover.revision(), id, input.prescriptionListId(), input.eventType().trim());
                // An old attestation/acceptance is no longer valid once a material change is known.
                core.touchContent(handover.id());
            }
            audit.append("handover.source_event.ingest", actor, HandoverService.handoverTarget(handover.id()),
                    List.of(new AuditEvent.AuditTarget("SourceEvent", id.toString(), null)));
            return new SourceEventView(id, input.source().trim(), input.eventKey().trim(), input.sourceEventId(), input.eventVersion(),
                    input.eventType().trim(), handover.id(), input.prescriptionListId(), input.eventTime(), received, eventStatus,
                    late, false);
        });
    }

    private record OriginalEvent(Long patientId, Instant eventTime, String authorName, String reason,
            String correlationId, String cancellationOf, String correctionOf, String payload) {}

    public List<SourceEventView> list(HandoverService.Actor actor, UUID handoverId) {
        return tx.execute(status -> {
            core.access(actor, core.row(handoverId, false));
            return jdbc.query("SELECT id, source, event_key, source_event_id, event_version, event_type, handover_id, "
                            + "prescription_list_id, event_time, received_at, status, late FROM handover_source_events "
                            + "WHERE handover_id = ? ORDER BY received_at, id",
                    (rs, index) -> new SourceEventView(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getLong(5), rs.getString(6), rs.getObject(7, UUID.class), rs.getObject(8, UUID.class),
                            instant(rs.getTimestamp(9)), rs.getTimestamp(10).toInstant(), rs.getString(11), rs.getBoolean(12), false),
                    handoverId);
        });
    }

    private static void validate(SourceEvent input) {
        if (input == null || input.source() == null || input.source().isBlank() || input.eventKey() == null || input.eventKey().isBlank()
                || input.eventType() == null || input.eventType().isBlank() || input.eventVersion() < 0
                || input.source().length() > 100 || input.eventKey().length() > 500 || input.eventType().length() > 100
                || input.payload() != null && input.payload().length() > 20000 || input.reason() != null && input.reason().length() > 1000
                || input.authorName() != null && input.authorName().length() > 500
                || input.prescriptionListId() == null && input.patientId() != null
                || !Set.of("RECEIVED", "APPLIED", "REJECTED", "UNKNOWN", "UNAVAILABLE",
                        "CANCELLED", "CORRECTED").contains(status(input.status()))) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректна подія джерела; події не вигадуються.");
        }
    }

    private static String status(String value) {
        return value == null || value.isBlank() ? "UNKNOWN" : value;
    }

    private static Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}