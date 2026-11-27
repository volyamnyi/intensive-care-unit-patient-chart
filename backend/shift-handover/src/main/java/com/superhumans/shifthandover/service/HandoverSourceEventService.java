package com.superhumans.shifthandover.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Append-only source event ledger. Source redelivery is idempotent; old versions never overwrite newer source. */
public final class HandoverSourceEventService {
    public record SourceEvent(UUID handoverId, UUID episodeId, Long patientId, String source, String eventKey,
            String sourceEventId, long eventVersion, String eventType, Instant eventTime, String authorName,
            String reason, String correlationId, String cancellationOf, String correctionOf, boolean late,
            String status, String payload) {}
    public record SourceEventView(UUID id, String source, String eventKey, String sourceEventId, long eventVersion,
            String eventType, UUID handoverId, UUID episodeId, Instant eventTime, Instant receivedAt, String status,
            boolean late, boolean duplicate) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    public HandoverSourceEventService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
    }

    public SourceEventView ingest(HandoverService.Actor actor, SourceEvent input) {
        validate(input);
        return tx.execute(status -> {
            if (input.handoverId() != null) {
                core.access(actor, core.row(input.handoverId(), false));
            }
            var existing = jdbc.query("SELECT id, source, event_key, source_event_id, event_version, event_type, handover_id, "
                            + "episode_id, event_time, received_at, status, late FROM handover_source_events WHERE source = ? AND event_key = ?",
                    (rs, index) -> new SourceEventView(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getLong(5), rs.getString(6), rs.getObject(7, UUID.class), rs.getObject(8, UUID.class),
                            instant(rs.getTimestamp(9)), rs.getTimestamp(10).toInstant(), rs.getString(11), rs.getBoolean(12), true),
                    input.source().trim(), input.eventKey().trim());
            if (!existing.isEmpty()) {
                return existing.getFirst();
            }
            UUID id = UUID.randomUUID();
            Instant received = clock.instant();
            boolean late = input.late() || input.eventTime() != null && input.eventTime().isBefore(received);
            jdbc.update("INSERT INTO handover_source_events (id, source, event_key, source_event_id, event_version, event_type, "
                            + "handover_id, episode_id, patient_id, event_time, received_at, author_id, author_name, reason, "
                            + "correlation_id, cancellation_of, correction_of, late, status, payload, created_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", id, input.source().trim(),
                    input.eventKey().trim(), input.sourceEventId(), input.eventVersion(), input.eventType().trim(), input.handoverId(),
                    input.episodeId(), input.patientId(), timestamp(input.eventTime()), Timestamp.from(received), actor.id(),
                    input.authorName(), input.reason(), input.correlationId(), input.cancellationOf(), input.correctionOf(), late,
                    status(input.status()), input.payload() == null ? "" : input.payload(), Timestamp.from(received));
            return new SourceEventView(id, input.source().trim(), input.eventKey().trim(), input.sourceEventId(), input.eventVersion(),
                    input.eventType().trim(), input.handoverId(), input.episodeId(), input.eventTime(), received, status(input.status()),
                    late, false);
        });
    }

    public List<SourceEventView> list(HandoverService.Actor actor, UUID handoverId) {
        return tx.execute(status -> {
            core.access(actor, core.row(handoverId, false));
            return jdbc.query("SELECT id, source, event_key, source_event_id, event_version, event_type, handover_id, episode_id, "
                            + "event_time, received_at, status, late FROM handover_source_events WHERE handover_id = ? ORDER BY received_at, id",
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
                || input.authorName() != null && input.authorName().length() > 500) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Invalid source event; no event is invented.");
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
