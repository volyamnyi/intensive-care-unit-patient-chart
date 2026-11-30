package com.superhumans.shifthandover.service;

import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import com.superhumans.shifthandover.domain.DailyShift;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicit list-scoped PPR; a PPR list is included in the next editable handover draft. */
public final class HandoverListPprService {
    public record Change(UUID requestKey, long expectedSourceVersion, boolean active, String reason, UUID departmentId) {}
    public record Event(UUID id, UUID prescriptionListId, UUID departmentId, long sourceVersion, boolean active,
            String reason, long actorId, Instant recordedAt) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Supplier<HandoverPrescriptionDirectory> prescriptions;

    public HandoverListPprService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            Supplier<HandoverPrescriptionDirectory> prescriptions) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.prescriptions = prescriptions;
    }

    public Event change(HandoverService.Actor actor, UUID listId, Change input) {
        if (listId == null || input == null || input.departmentId() == null || input.requestKey() == null
                || input.expectedSourceVersion() < 0 || input.reason() == null || input.reason().isBlank()
                || input.reason().length() > 500) {
            throw new HandoverFailure(400, "VALIDATION_ERROR",
                    "Потрібні листок, ключ запиту, версія джерела та причина.");
        }
        HandoverPrescriptionDirectory directory = prescriptions.get();
        if (directory == null) {
            throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE", "Джерело листків недоступне.");
        }
        HandoverPrescriptionDirectory.ListSnapshot list;
        try {
            list = directory.load(listId).orElseThrow(() ->
                    new HandoverFailure(404, "NOT_FOUND", "Листок лікарських призначень не знайдено."));
        } catch (RuntimeException unavailable) {
            if (unavailable instanceof HandoverFailure failure) {
                throw failure;
            }
            throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE",
                    "Джерело листків лікарських призначень тимчасово недоступне.");
        }
        if (!listId.equals(list.id())) {
            throw new HandoverFailure(404, "NOT_FOUND", "Листок лікарських призначень не знайдено.");
        }
        if (input.active() && "Finished".equals(list.status())) {
            throw new HandoverFailure(422, "BUSINESS_RULE", "Завершений листок не можна позначити як ППР.");
        }
        UUID departmentId = jdbc.query("SELECT department_id FROM handover_departments WHERE mis_department_id = ?",
                (rs, index) -> rs.getObject(1, UUID.class), list.departmentId()).stream().findFirst().orElse(null);
        if (departmentId == null || !departmentId.equals(input.departmentId())
                || !core.departmentAccess(actor, departmentId)) {
            throw new HandoverFailure(404, "NOT_FOUND", "Листок не належить доступному відділенню.");
        }
        String hash = hash(listId + "|" + input);
        return tx.execute(status -> {
            var previous = jdbc.query("SELECT * FROM handover_list_ppr_events WHERE actor_id = ? AND request_key = ?",
                    (rs, index) -> {
                        if (!hash.equals(rs.getString("payload_hash"))) {
                            throw new HandoverFailure(409, "IDEMPOTENCY_CONFLICT", "Ключ запиту вже використано.");
                        }
                        return event(rs);
                    }, actor.id(), input.requestKey());
            if (!previous.isEmpty()) {
                return previous.getFirst();
            }
            jdbc.update("INSERT INTO handover_list_ppr_flags (prescription_list_id, department_id, patient_id, "
                            + "document_name, list_version, status) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                    list.id(), departmentId, list.patientId(), list.documentName(), list.version(), list.status());
            long version = jdbc.queryForObject("SELECT source_version FROM handover_list_ppr_flags "
                    + "WHERE prescription_list_id = ? FOR UPDATE", Long.class, listId);
            if (version != input.expectedSourceVersion()) {
                throw new HandoverFailure(409, "VERSION_CONFLICT", "Ознаку ППР змінено. Оновіть версію джерела.");
            }
            long next = version + 1;
            Instant now = clock.instant();
            UUID eventId = UUID.randomUUID();
            jdbc.update("UPDATE handover_list_ppr_flags SET active = ?, source_version = ?, reason = ?, actor_id = ?, "
                            + "recorded_at = ?, list_version = ?, status = ?, document_name = ? "
                            + "WHERE prescription_list_id = ?",
                    input.active(), next, input.reason(), actor.id(), Timestamp.from(now), list.version(), list.status(),
                    list.documentName(), listId);
            jdbc.update("INSERT INTO handover_list_ppr_events (id, prescription_list_id, department_id, source_version, "
                            + "active, reason, actor_id, request_key, payload_hash, recorded_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    eventId, listId, departmentId, next, input.active(), input.reason(), actor.id(), input.requestKey(),
                    hash, Timestamp.from(now));
            if (input.active()) {
                synchronize(actor, list, departmentId, now);
            }
            return new Event(eventId, listId, departmentId, next, input.active(), input.reason(), actor.id(), now);
        });
    }

    public List<Event> history(HandoverService.Actor actor, UUID departmentId, UUID listId) {
        return tx.execute(status -> {
            if (!core.departmentAccess(actor, departmentId)) {
                throw new HandoverFailure(404, "NOT_FOUND", "Відділення недоступне.");
            }
            return jdbc.query("SELECT * FROM handover_list_ppr_events WHERE department_id = ? "
                            + "AND prescription_list_id = ? ORDER BY source_version",
                    (rs, index) -> event(rs), departmentId, listId);
        });
    }

    private void synchronize(HandoverService.Actor actor, HandoverPrescriptionDirectory.ListSnapshot list,
            UUID departmentId, Instant now) {
        var ids = jdbc.query("SELECT id FROM handovers WHERE department_id = ? AND incoming_date >= ? "
                        + "AND status <> 'COMPLETED' ORDER BY incoming_date, id",
                (rs, index) -> rs.getObject(1, UUID.class), departmentId, DailyShift.containing(now).date());
        for (UUID handoverId : ids) {
            var row = core.row(handoverId, true);
            if (!List.of("DRAFT", "RETURNED", "READY_TO_SUBMIT").contains(row.status())) {
                continue;
            }
            Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots "
                            + "WHERE handover_id = ? AND revision = ? AND prescription_list_id = ?",
                    Integer.class, handoverId, row.revision(), list.id());
            if (count == null || count == 0) {
                jdbc.update("INSERT INTO handover_patient_snapshots (id, handover_id, revision, episode_id, "
                                + "prescription_list_id, patient_id, department_id, hospitalization_id, episode_version, "
                                + "episode_status, ward, bed, inclusion_reason, content, prescription_snapshot, "
                                + "prescription_list_version) VALUES (?, ?, ?, NULL, ?, ?, ?, ?, 0, ?, NULL, NULL, 'PPR', '{}', ?, ?)",
                        UUID.randomUUID(), handoverId, row.revision(), list.id(), list.patientId(), departmentId,
                        list.hospitalizationId(), list.status(), HandoverPrescriptionSnapshot.encode(list.items()),
                        list.version());
                core.touchContent(handoverId);
            }
        }
    }

    private static Event event(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Event(rs.getObject("id", UUID.class), rs.getObject("prescription_list_id", UUID.class),
                rs.getObject("department_id", UUID.class), rs.getLong("source_version"), rs.getBoolean("active"),
                rs.getString("reason"), rs.getLong("actor_id"), rs.getTimestamp("recorded_at").toInstant());
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}