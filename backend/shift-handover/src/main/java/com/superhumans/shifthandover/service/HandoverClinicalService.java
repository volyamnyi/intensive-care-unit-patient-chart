package com.superhumans.shifthandover.service;

import com.superhumans.handovercontract.HandoverEpisodeReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;

/** Manual clinical capture, attestation and actual-actor review; every mutation is audited/idempotent. */
public final class HandoverClinicalService {
    private record ExistingCard(UUID id, String inclusionReason) {}
    public record Mutation(UUID requestKey, int expectedVersion, int revision) {}
    public record CardInput(Mutation mutation, UUID episodeId, String inclusionReason, Map<String, String> content) {}
    public record Attest(Mutation mutation, String reason, String provenance, boolean complete) {}
    public record Card(UUID id, UUID episodeId, long patientId, UUID hospitalizationId, String ward, String bed,
            String inclusionReason, Map<String, String> content, boolean reviewed) {}
    public record Source(UUID id, String mode, long actorId, Instant attestedAt, String reason, String provenance,
            String statisticsStatus, String warning) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Supplier<HandoverEpisodeReader> episodes;

    public HandoverClinicalService(HandoverService core, JdbcTemplate jdbc, Clock clock,
            Supplier<HandoverEpisodeReader> episodes) {
        this.core = core;
        this.jdbc = jdbc;
        this.clock = clock;
        this.episodes = episodes;
    }

    public HandoverService.Result putCard(HandoverService.Actor actor, UUID id, CardInput input) {
        var mutation = required(input.mutation());
        String content = HandoverClinicalContent.encode(input.content());
        if (input.episodeId() == null || input.inclusionReason() == null || input.inclusionReason().isBlank()
                || input.inclusionReason().length() > 500) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Потрібен епізод і причина включення.");
        }
        return core.contentCommand(actor, id, mutation.requestKey(), mutation.expectedVersion(), mutation.revision(),
                hash("CARD", mutation.toString(), input.episodeId().toString(), input.inclusionReason(), content),
                "CARD_EDIT", null, row -> {
                    outgoing(actor, row);
                    HandoverService.editable(row);
                    var port = episodes.get();
                    if (port == null) {
                        throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE", "Джерело епізодів недоступне.");
                    }
                    var episode = ManualHandoverSourceGuard.read(port, input.episodeId());
                    if (episode == null || !input.episodeId().equals(episode.id())
                            || !row.department().equals(episode.departmentId())) {
                        throw new HandoverFailure(404, "NOT_FOUND", "Епізод не знайдено у відділенні.");
                    }
                    var existing = jdbc.query("SELECT id, inclusion_reason FROM handover_patient_snapshots WHERE handover_id = ? "
                            + "AND revision = ? AND episode_id = ?", (rs, index) ->
                                    new ExistingCard(rs.getObject(1, UUID.class), rs.getString(2)),
                            id, row.revision(), episode.id());
                    if (existing.isEmpty()) {
                        if ("PPR".equalsIgnoreCase(input.inclusionReason().trim())
                                || "TASK".equalsIgnoreCase(input.inclusionReason().trim())) {
                            throw new HandoverFailure(422, "BUSINESS_RULE",
                                    "Причини PPR і TASK встановлюються лише сервером відповідного джерела.");
                        }
                        jdbc.update("INSERT INTO handover_patient_snapshots (id, handover_id, revision, episode_id, patient_id, "
                                + "department_id, hospitalization_id, episode_version, episode_status, ward, bed, inclusion_reason, content) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", UUID.randomUUID(), id, row.revision(),
                                episode.id(), episode.patientId(), episode.departmentId(), episode.hospitalizationId(),
                                episode.version(), episode.status(), episode.ward(), episode.bed(), input.inclusionReason(), content);
                    } else {
                        if (!existing.getFirst().inclusionReason().equals(input.inclusionReason())) {
                            throw new HandoverFailure(422, "BUSINESS_RULE",
                                    "Причину включення не можна змінити редагуванням картки.");
                        }
                        jdbc.update("UPDATE handover_patient_snapshots SET episode_version = ?, episode_status = ?, "
                                + "patient_id = ?, hospitalization_id = ?, ward = ?, bed = ?, content = ? WHERE id = ?",
                                episode.version(), episode.status(), episode.patientId(), episode.hospitalizationId(), episode.ward(),
                                episode.bed(), content, existing.getFirst().id());
                    }
                    core.touchContent(id);
                    return true;
                });
    }

    public HandoverService.Result attest(HandoverService.Actor actor, UUID id, Attest input) {
        var mutation = required(input.mutation());
        if (!input.complete() || input.reason() == null || input.reason().isBlank() || input.reason().length() > 500
                || input.provenance() == null || input.provenance().isBlank() || input.provenance().length() > 2000) {
            throw new HandoverFailure(400, "VALIDATION_ERROR",
                    "Явно засвідчіть повноту ручного резерву, його походження та причину.");
        }
        return core.contentCommand(actor, id, mutation.requestKey(), mutation.expectedVersion(), mutation.revision(),
                hash("ATTEST", mutation.toString(), input.reason(), input.provenance()), "SOURCE_ATTEST", input.reason(), row -> {
                    outgoing(actor, row);
                    HandoverService.editable(row);
                    UUID source = UUID.randomUUID();
                    jdbc.update("INSERT INTO handover_source_attestations (id, handover_id, revision, content_version, actor_id, "
                            + "reason, provenance, attested_at) SELECT ?, id, revision, content_version, ?, ?, ?, ? FROM handovers WHERE id = ?",
                            source, actor.id(), input.reason(), input.provenance(), Timestamp.from(clock.instant()), id);
                    jdbc.update("UPDATE handovers SET source_attestation_id = ? WHERE id = ?", source, id);
                    return true;
                });
    }

    public HandoverService.Result acknowledge(HandoverService.Actor actor, UUID id, Mutation input) {
        var mutation = required(input);
        return core.contentCommand(actor, id, mutation.requestKey(), mutation.expectedVersion(), mutation.revision(),
                hash("ACK_SOURCE", mutation.toString()), "SOURCE_ACK", null, row -> {
                    incoming(actor, row);
                    UUID source = jdbc.queryForObject("SELECT source_attestation_id FROM handovers WHERE id = ?", UUID.class, id);
                    if (source == null) {
                        throw new HandoverFailure(422, "BUSINESS_RULE", "Немає засвідченого ручного резерву.");
                    }
                    if (jdbc.queryForObject("SELECT COUNT(*) FROM handover_recipient_source_acks "
                            + "WHERE attestation_id = ? AND actor_id = ? AND assignment_epoch = ?",
                            Integer.class, source, actor.id(), row.assignmentEpoch()) == 0) {
                        jdbc.update("INSERT INTO handover_recipient_source_acks "
                                + "(id, handover_id, revision, attestation_id, actor_id, acknowledged_at, assignment_epoch) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                                UUID.randomUUID(), id, row.revision(), source, actor.id(),
                                Timestamp.from(clock.instant()), row.assignmentEpoch());
                    }
                    return false;
                });
    }

    public HandoverService.Result review(HandoverService.Actor actor, UUID id, UUID snapshot, Mutation input, boolean reviewed) {
        var mutation = required(input);
        return core.contentCommand(actor, id, mutation.requestKey(), mutation.expectedVersion(), mutation.revision(),
                hash("REVIEW", mutation.toString(), snapshot.toString(), Boolean.toString(reviewed)),
                reviewed ? "CARD_REVIEW" : "CARD_UNREVIEW", null, row -> {
                    incoming(actor, row);
                    if (jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots "
                            + "WHERE id = ? AND handover_id = ? AND revision = ?", Integer.class, snapshot, id, row.revision()) != 1) {
                        throw new HandoverFailure(404, "NOT_FOUND", "Картку редакції не знайдено.");
                    }
                    jdbc.update("INSERT INTO handover_patient_reviews "
                            + "(id, snapshot_id, actor_id, reviewed, aggregate_version, recorded_at, assignment_epoch) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?)", UUID.randomUUID(), snapshot, actor.id(), reviewed,
                            row.version() + 1, Timestamp.from(clock.instant()), row.assignmentEpoch());
                    return false;
                });
    }

    public List<Card> cards(HandoverService.Actor actor, UUID id, int revision) {
        core.revision(actor, id, revision); // Same department/object authorization as immutable revision reads.
        Map<UUID, Boolean> reviews = jdbc.query("SELECT r.snapshot_id, r.reviewed FROM handover_patient_reviews r "
                        + "JOIN handover_patient_snapshots s ON s.id = r.snapshot_id "
                        + "JOIN handovers h ON h.id = s.handover_id "
                        + "WHERE s.handover_id = ? AND s.revision = ? AND r.actor_id = ? "
                        + "AND (s.revision <> h.revision OR r.assignment_epoch = h.assignment_epoch) ORDER BY r.aggregate_version",
                rs -> {
                    Map<UUID, Boolean> latest = new java.util.HashMap<>();
                    while (rs.next()) {
                        latest.put(rs.getObject(1, UUID.class), rs.getBoolean(2));
                    }
                    return latest;
                }, id, revision, actor.id());
        return jdbc.query("SELECT * FROM handover_patient_snapshots WHERE handover_id = ? AND revision = ? ORDER BY episode_id",
                (rs, index) -> {
                    UUID snapshot = rs.getObject("id", UUID.class);
                    return new Card(snapshot, rs.getObject("episode_id", UUID.class), rs.getLong("patient_id"),
                            rs.getObject("hospitalization_id", UUID.class), rs.getString("ward"), rs.getString("bed"),
                            rs.getString("inclusion_reason"), HandoverClinicalContent.decode(rs.getString("content")),
                            Boolean.TRUE.equals(reviews.get(snapshot)));
                }, id, revision);
    }

    public Source source(HandoverService.Actor actor, UUID id, int revision) {
        core.revision(actor, id, revision);
        var rows = jdbc.query("SELECT s.* FROM handover_source_attestations s JOIN handover_revisions r "
                + "ON r.handover_id = s.handover_id AND r.revision = s.revision JOIN handovers h ON h.id = r.handover_id "
                + "WHERE r.handover_id = ? AND r.revision = ? AND s.id = "
                + "CASE WHEN r.frozen_at IS NOT NULL THEN r.source_attestation_id ELSE h.source_attestation_id END",
                (rs, index) -> new Source(rs.getObject("id", UUID.class), "MANUAL_FALLBACK", rs.getLong("actor_id"),
                        rs.getTimestamp("attested_at").toInstant(), rs.getString("reason"), rs.getString("provenance"),
                        "UNAVAILABLE", "Ручні дані. Не автоматична статистика чи гарантія повноти MIS."), id, revision);
        if (rows.isEmpty()) {
            throw new HandoverFailure(404, "NOT_FOUND", "Ручний резерв не засвідчено.");
        }
        return rows.getFirst();
    }

    private void outgoing(HandoverService.Actor actor, HandoverService.Row row) {
        if (actor.id() != row.outgoing() || !List.of("DOCTOR", "HEAD_OF_DEPARTMENT").contains(actor.role())
                || !core.member(actor.id(), row.department(), false)) {
            throw new HandoverFailure(403, "FORBIDDEN", "Зміст засвідчує призначений лікар, який здає зміну.");
        }
    }

    private void incoming(HandoverService.Actor actor, HandoverService.Row row) {
        if (!"AWAITING_ACCEPTANCE".equals(row.status())) {
            throw new HandoverFailure(422, "BUSINESS_RULE", "Редакція ще не очікує прийняття.");
        }
        if (!(actor.id() == row.incoming() && List.of("DOCTOR", "HEAD_OF_DEPARTMENT").contains(actor.role())
                && core.member(actor.id(), row.department(), false)) && !core.administrative(actor, row, true)) {
            throw new HandoverFailure(403, "FORBIDDEN", "Немає повноважень приймача.");
        }
    }

    private static Mutation required(Mutation value) {
        if (value == null) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Потрібні параметри редакції.");
        }
        return value;
    }

    private static String hash(String... fields) {
        StringBuilder input = new StringBuilder();
        for (String field : fields) {
            input.append(field.length()).append(':').append(field);
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(input.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
