package com.superhumans.shifthandover.service;

import com.superhumans.handovercontract.HandoverEpisodeReader;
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
    private final HandoverSourceChangeService changes;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Supplier<HandoverEpisodeReader> episodes;
    private final HandoverMaterialityService materiality;

    public HandoverSourceEventService(HandoverService core, HandoverSourceChangeService changes,
            JdbcTemplate jdbc, TransactionTemplate tx, Clock clock, Supplier<HandoverEpisodeReader> episodes) {
        this(core, changes, jdbc, tx, clock, episodes, null);
    }

    public HandoverSourceEventService(HandoverService core, HandoverSourceChangeService changes,
            JdbcTemplate jdbc, TransactionTemplate tx, Clock clock, Supplier<HandoverEpisodeReader> episodes,
            HandoverMaterialityService materiality) {
        this.core = core;
        this.changes = changes;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.episodes = episodes;
        this.materiality = materiality;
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
                            + "episode_id, event_time, received_at, status, late FROM handover_source_events WHERE source = ? AND event_key = ?",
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
                        || !Objects.equals(input.episodeId(), previous.episodeId())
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
            if (input.episodeId() != null) {
                HandoverEpisodeReader reader = episodes.get();
                if (reader == null) {
                    throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE", "Джерело епізодів недоступне.");
                }
                var episode = ManualHandoverSourceGuard.read(reader, input.episodeId());
                if (episode == null || !input.episodeId().equals(episode.id())
                        || !handover.department().equals(episode.departmentId())
                        || input.patientId() != null && input.patientId() != episode.patientId()) {
                    throw new HandoverFailure(404, "NOT_FOUND", "Епізод не знайдено у відділенні передачі.");
                }
            }
            Target target = target(actor, input);
            boolean stale = input.episodeId() != null && stale(input);
            UUID id = UUID.randomUUID();
            Instant received = clock.instant();
            boolean late = input.late() || input.eventTime() != null && input.eventTime().isBefore(received);
            String eventStatus = stale ? "REJECTED" : status(input.status());
            UUID linked = target == null ? input.handoverId() : target.id();
            String policy = materiality == null ? HandoverMaterialityService.RULE_NOT_CONFIGURED
                    : materiality.classify(handover.department(), input.source(), input.eventType());
            jdbc.update("INSERT INTO handover_source_events (id, source, event_key, source_event_id, event_version, event_type, "
                            + "handover_id, episode_id, patient_id, event_time, received_at, author_id, author_name, reason, "
                            + "correlation_id, cancellation_of, correction_of, late, status, payload, created_at, materiality_policy) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", id, input.source().trim(),
                    input.eventKey().trim(), input.sourceEventId(), input.eventVersion(), input.eventType().trim(), linked,
                    input.episodeId(), input.patientId(), timestamp(input.eventTime()), Timestamp.from(received), actor.id(),
                    input.authorName(), input.reason(), input.correlationId(), input.cancellationOf(), input.correctionOf(), late,
                    eventStatus, input.payload() == null ? "" : input.payload(), Timestamp.from(received), policy);
            if (!stale && input.episodeId() != null) {
                watermark(input, received);
            }
            if (!stale && ("MATERIAL".equals(policy) || "PLAN_BASELINE".equals(policy)) && target != null
                    && !"COMPLETED".equals(target.status())) {
                changes.record(target.id(), target.revision(), id, input.episodeId(), input.eventType().trim());
                // An old attestation/acceptance is no longer valid once a material change is known.
                core.touchContent(target.id());
            }
            return new SourceEventView(id, input.source().trim(), input.eventKey().trim(), input.sourceEventId(), input.eventVersion(),
                    input.eventType().trim(), linked, input.episodeId(), input.eventTime(), received, eventStatus,
                    late, false);
        });
    }

    private record OriginalEvent(Long patientId, Instant eventTime, String authorName, String reason,
            String correlationId, String cancellationOf, String correctionOf, String payload) {}

    /** Older source versions are recorded as REJECTED and never roll back a newer watermark. */
    private boolean stale(SourceEvent input) {
        var versions = jdbc.query("SELECT event_version FROM handover_source_watermarks WHERE episode_id = ? AND source = ?",
                (rs, index) -> rs.getLong(1), input.episodeId(), input.source().trim());
        return !versions.isEmpty() && input.eventVersion() <= versions.getFirst();
    }

    private void watermark(SourceEvent input, Instant received) {
        int updated = jdbc.update("UPDATE handover_source_watermarks SET event_version = ?, event_key = ?, updated_at = ? "
                        + "WHERE episode_id = ? AND source = ?", input.eventVersion(), input.eventKey().trim(),
                Timestamp.from(received), input.episodeId(), input.source().trim());
        if (updated == 0) {
            jdbc.update("INSERT INTO handover_source_watermarks (episode_id, source, event_version, event_key, updated_at) "
                            + "VALUES (?, ?, ?, ?, ?)", input.episodeId(), input.source().trim(), input.eventVersion(),
                    input.eventKey().trim(), Timestamp.from(received));
        }
    }

    /**
     * Only an explicitly supplied handover or an episode visible to the caller is linked.
     * An event without a resolvable target is still recorded; no card is invented.
     */
    private Target target(HandoverService.Actor actor, SourceEvent input) {
        if (input.handoverId() != null) {
            var row = core.row(input.handoverId(), false);
            return new Target(row.id(), row.revision(), row.status());
        }
        if (input.episodeId() == null) {
            return null;
        }
        var targets = jdbc.query("SELECT h.id, h.revision, h.status, h.department_id FROM handovers h "
                        + "JOIN handover_patient_snapshots p ON p.handover_id = h.id AND p.revision = h.revision "
                        + "WHERE p.episode_id = ? AND h.status IN ('DRAFT','READY_TO_SUBMIT','AWAITING_ACCEPTANCE','RETURNED') "
                        + "ORDER BY h.created_at DESC, h.id LIMIT 1",
                (rs, index) -> new Target(rs.getObject(1, UUID.class), rs.getInt(2), rs.getString(3),
                        rs.getObject(4, UUID.class)), input.episodeId());
        if (targets.isEmpty() || !core.departmentAccess(actor, targets.getFirst().department())) {
            return null;
        }
        return targets.getFirst();
    }

    private record Target(UUID id, int revision, String status, UUID department) {
        Target(UUID id, int revision, String status) {
            this(id, revision, status, null);
        }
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
                || input.authorName() != null && input.authorName().length() > 500
                || input.episodeId() == null && input.patientId() != null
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
