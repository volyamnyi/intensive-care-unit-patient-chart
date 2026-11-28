package com.superhumans.shifthandover.service;

import com.superhumans.handovercontract.HandoverEpisodeReader;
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

/** Explicit manual source, not an inferred risk score and never an MIS/ICU write. */
public final class HandoverPprService {
    public record Change(UUID requestKey, long expectedSourceVersion, boolean active, String reason, UUID departmentId) {}
    public record Event(UUID id, UUID episodeId, UUID departmentId, long sourceVersion, boolean active,
            String reason, long actorId, Instant recordedAt) {}
    private final HandoverService core;
    private final HandoverSourceEventService sources;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Supplier<HandoverEpisodeReader> episodes;

    public HandoverPprService(HandoverService core, HandoverSourceEventService sources, JdbcTemplate jdbc,
            TransactionTemplate tx, Clock clock, Supplier<HandoverEpisodeReader> episodes) {
        this.core = core;
        this.sources = sources;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.episodes = episodes;
    }

    public Event change(HandoverService.Actor actor, UUID episodeId, Change input) {
        if (episodeId == null || input == null || input.departmentId() == null || input.requestKey() == null || input.expectedSourceVersion() < 0
                || input.reason() == null || input.reason().isBlank() || input.reason().length() > 500) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Потрібні епізод, ключ запиту, версія джерела та причина.");
        }
        var reader = episodes.get();
        if (reader == null) {
            throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE", "Джерело епізодів недоступне.");
        }
        var episode = ManualHandoverSourceGuard.read(reader, episodeId);
        if (episode == null || !episodeId.equals(episode.id()) || !input.departmentId().equals(episode.departmentId())) {
            throw new HandoverFailure(404, "NOT_FOUND", "Епізод не знайдено.");
        }
        if (input.active() && !"ACTIVE".equals(episode.status())) {
            throw new HandoverFailure(422, "BUSINESS_RULE", "Встановлення ППР потребує активного епізоду.");
        }
        String hash = hash(episodeId + "|" + input);
        return tx.execute(status -> {
            if (!("ADMINISTRATOR".equals(actor.role())
                    || List.of("DOCTOR", "HEAD_OF_DEPARTMENT").contains(actor.role())
                    && core.departmentAccess(actor, episode.departmentId()))) {
                throw new HandoverFailure(404, "NOT_FOUND", "Епізод не знайдено у доступному відділенні.");
            }
            var previous = jdbc.query("SELECT * FROM handover_ppr_events WHERE actor_id = ? AND request_key = ?",
                    (rs, index) -> {
                        if (!hash.equals(rs.getString("payload_hash"))) {
                            throw new HandoverFailure(409, "IDEMPOTENCY_CONFLICT", "Ключ запиту вже використано.");
                        }
                        return event(rs);
                    }, actor.id(), input.requestKey());
            if (!previous.isEmpty()) {
                return previous.getFirst();
            }
            jdbc.update("INSERT INTO handover_ppr_flags (episode_id, department_id, patient_id, hospitalization_id, "
                            + "episode_version, episode_status, ward, bed) VALUES (?, ?, ?, ?, ?, ?, ?, ?) "
                            + "ON CONFLICT DO NOTHING", episode.id(), episode.departmentId(), episode.patientId(),
                    episode.hospitalizationId(), episode.version(), episode.status(), episode.ward(), episode.bed());
            long version = jdbc.queryForObject("SELECT source_version FROM handover_ppr_flags WHERE episode_id = ? FOR UPDATE",
                    Long.class, episodeId);
            if (version != input.expectedSourceVersion()) {
                throw new HandoverFailure(409, "VERSION_CONFLICT", "Ознаку ППР змінено. Оновіть версію джерела.");
            }
            long next = version + 1;
            UUID event = UUID.randomUUID();
            Instant now = clock.instant();
            jdbc.update("UPDATE handover_ppr_flags SET department_id = ?, patient_id = ?, hospitalization_id = ?, "
                            + "episode_version = ?, episode_status = ?, ward = ?, bed = ?, active = ?, source_version = ?, "
                            + "reason = ?, actor_id = ?, recorded_at = ? WHERE episode_id = ?",
                    episode.departmentId(), episode.patientId(), episode.hospitalizationId(), episode.version(),
                    episode.status(), episode.ward(), episode.bed(), input.active(), next, input.reason(), actor.id(),
                    Timestamp.from(now), episodeId);
            jdbc.update("INSERT INTO handover_ppr_events (id, episode_id, department_id, source_version, active, reason, "
                            + "actor_id, request_key, payload_hash, recorded_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    event, episodeId, episode.departmentId(), next, input.active(), input.reason(), actor.id(),
                    input.requestKey(), hash, Timestamp.from(now));
            synchronize(actor, episode, input, event, next, now);
            return new Event(event, episodeId, episode.departmentId(), next, input.active(), input.reason(), actor.id(), now);
        });
    }

    public List<Event> history(HandoverService.Actor actor, UUID departmentId, UUID episodeId) {
        return tx.execute(status -> {
            if (!core.departmentAccess(actor, departmentId)) {
                throw new HandoverFailure(404, "NOT_FOUND", "Відділення недоступне.");
            }
            return jdbc.query("SELECT * FROM handover_ppr_events WHERE department_id = ? AND episode_id = ? ORDER BY source_version",
                    (rs, index) -> event(rs), departmentId, episodeId);
        });
    }

    private void synchronize(HandoverService.Actor actor, HandoverEpisodeReader.Episode episode, Change input,
            UUID sourceEvent, long version, Instant now) {
        // A next-shift draft may already exist when the PPR decision is made.
        // Keep earlier completed evidence untouched, but synchronize every
        // current/future non-terminal handover so no pre-created draft loses it.
        var ids = jdbc.query("SELECT id FROM handovers WHERE department_id = ? AND incoming_date >= ? "
                        + "AND status <> 'COMPLETED' ORDER BY incoming_date, id",
                (rs, index) -> rs.getObject(1, UUID.class), episode.departmentId(), DailyShift.containing(now).date());
        for (UUID id : ids) {
            var row = core.row(id, true);
            if (input.active() && List.of("DRAFT", "RETURNED", "READY_TO_SUBMIT").contains(row.status())) {
                Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots "
                        + "WHERE handover_id = ? AND revision = ? AND episode_id = ?", Integer.class, id, row.revision(), episode.id());
                if (count == 0) {
                    jdbc.update("INSERT INTO handover_patient_snapshots (id, handover_id, revision, episode_id, patient_id, "
                                    + "department_id, hospitalization_id, episode_version, episode_status, ward, bed, inclusion_reason, content) "
                                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", UUID.randomUUID(), id, row.revision(),
                            episode.id(), episode.patientId(), episode.departmentId(), episode.hospitalizationId(),
                            episode.version(), episode.status(), episode.ward(), episode.bed(), "PPR", "{}");
                }
            }
            // Removal never deletes a card; a frozen composition is never rewritten.
            sources.ingest(actor, new HandoverSourceEventService.SourceEvent(id, episode.id(), episode.patientId(),
                    "MANUAL_PPR", sourceEvent.toString(), sourceEvent.toString(), version,
                    input.active() ? "PPR_ADDED" : "PPR_REMOVED", now, null, input.reason(), null,
                    null, null, false, "RECEIVED", "{}"));
        }
    }

    private static Event event(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Event(rs.getObject("id", UUID.class), rs.getObject("episode_id", UUID.class),
                rs.getObject("department_id", UUID.class), rs.getLong("source_version"), rs.getBoolean("active"),
                rs.getString("reason"), rs.getLong("actor_id"), rs.getTimestamp("recorded_at").toInstant());
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
