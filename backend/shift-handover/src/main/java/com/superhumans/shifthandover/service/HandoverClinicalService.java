package com.superhumans.shifthandover.service;

import com.superhumans.handovercontract.HandoverEpisodeReader;
import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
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
    public record CardInput(Mutation mutation, UUID episodeId, UUID prescriptionListId, String inclusionReason,
            Map<String, String> content) {
        public CardInput(Mutation mutation, UUID episodeId, String inclusionReason, Map<String, String> content) {
            this(mutation, episodeId, null, inclusionReason, content);
        }
    }
    public record Attest(Mutation mutation, String reason, String provenance, boolean complete) {}
    public record Card(UUID id, UUID episodeId, UUID prescriptionListId, String prescriptionDocumentName,
            String prescriptionStatus, String prescriptionSnapshot, long patientId, String patientName,
            UUID hospitalizationId, String ward, String bed, String inclusionReason, Map<String, String> content,
            boolean reviewed) {}
    public record Source(UUID id, String mode, long actorId, Instant attestedAt, String reason, String provenance,
            String statisticsStatus, String warning) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Supplier<HandoverEpisodeReader> episodes;
    private final Supplier<HandoverPrescriptionDirectory> prescriptions;

    public HandoverClinicalService(HandoverService core, JdbcTemplate jdbc, Clock clock,
            Supplier<HandoverEpisodeReader> episodes) {
        this(core, jdbc, clock, episodes, () -> null);
    }

    public HandoverClinicalService(HandoverService core, JdbcTemplate jdbc, Clock clock,
            Supplier<HandoverEpisodeReader> episodes,
            Supplier<HandoverPrescriptionDirectory> prescriptions) {
        this.core = core;
        this.jdbc = jdbc;
        this.clock = clock;
        this.episodes = episodes;
        this.prescriptions = prescriptions;
    }

    public HandoverService.Result putCard(HandoverService.Actor actor, UUID id, CardInput input) {
        var mutation = required(input.mutation());
        String content = HandoverClinicalContent.encode(input.content());
        boolean listCard = input.prescriptionListId() != null;
        if (listCard == (input.episodeId() != null)) {
            throw new HandoverFailure(400, "VALIDATION_ERROR",
                    "Потрібен рівно один source: листок лікарських призначень або ICU-епізод.");
        }
        if (input.inclusionReason() == null || input.inclusionReason().isBlank()
                || input.inclusionReason().length() > 500) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Потрібна причина включення.");
        }
        return core.contentCommand(actor, id, mutation.requestKey(), mutation.expectedVersion(), mutation.revision(),
                hash("CARD", mutation.toString(), String.valueOf(input.episodeId()),
                        String.valueOf(input.prescriptionListId()), input.inclusionReason(), content),
                "CARD_EDIT", null, row -> {
                    outgoing(actor, row);
                    HandoverService.editable(row);
                    if (listCard) {
                        putListCard(row, input, content);
                    } else {
                        putEpisodeCard(row, input, content);
                    }
                    core.touchContent(id);
                    if ("true".equals(input.content().get("reconstructionPerfusionSuspicion"))) {
                        core.event(actor, id, row.revision(), "PERFUSION_ESCALATION",
                                "Підозра порушення перфузії клаптя: " + input.content().get("reconstructionEscalationRecipient"));
                    }
                    return true;
                });
    }

    private void putListCard(HandoverService.Row row, CardInput input, String content) {
        HandoverPrescriptionDirectory directory = prescriptions.get();
        if (directory == null) {
            throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE",
                    "Джерело листків лікарських призначень недоступне.");
        }
        var list = directory.load(input.prescriptionListId()).orElseThrow(() ->
                new HandoverFailure(404, "NOT_FOUND", "Листок лікарських призначень не знайдено."));
        if ("Finished".equals(list.status())) {
            throw new HandoverFailure(422, "BUSINESS_RULE", "Завершений листок не можна включити в передачу.");
        }
        UUID mapped = jdbc.query("SELECT department_id FROM handover_departments WHERE mis_department_id = ?",
                (rs, index) -> rs.getObject(1, UUID.class), list.departmentId()).stream().findFirst().orElse(null);
        if (mapped == null || !row.department().equals(mapped)) {
            throw new HandoverFailure(404, "NOT_FOUND", "Листок не належить відділенню передачі.");
        }
        var existing = jdbc.query("SELECT id, inclusion_reason FROM handover_patient_snapshots "
                        + "WHERE handover_id = ? AND revision = ? AND prescription_list_id = ?",
                (rs, index) -> new ExistingCard(rs.getObject(1, UUID.class), rs.getString(2)),
                row.id(), row.revision(), list.id());
        String snapshot = HandoverPrescriptionSnapshot.encode(list.items());
        if (existing.isEmpty()) {
            if ("PPR".equalsIgnoreCase(input.inclusionReason().trim())
                    || "TASK".equalsIgnoreCase(input.inclusionReason().trim())) {
                throw new HandoverFailure(422, "BUSINESS_RULE",
                        "Причини ППР і завдання встановлюються лише відповідним серверним джерелом.");
            }
            jdbc.update("INSERT INTO handover_patient_snapshots (id, handover_id, revision, episode_id, "
                            + "prescription_list_id, patient_id, department_id, hospitalization_id, episode_version, "
                            + "episode_status, ward, bed, inclusion_reason, content, prescription_snapshot, "
                            + "prescription_list_version) VALUES (?, ?, ?, NULL, ?, ?, ?, ?, 0, ?, NULL, NULL, ?, ?, ?, ?)",
                    UUID.randomUUID(), row.id(), row.revision(), list.id(), list.patientId(), row.department(),
                    list.hospitalizationId(), list.status(), input.inclusionReason(), content, snapshot, list.version());
        } else {
            if (!existing.getFirst().inclusionReason().equals(input.inclusionReason())) {
                throw new HandoverFailure(422, "BUSINESS_RULE",
                        "Причину включення не можна змінити редагуванням картки.");
            }
            jdbc.update("UPDATE handover_patient_snapshots SET patient_id = ?, department_id = ?, "
                            + "hospitalization_id = ?, episode_status = ?, content = ?, prescription_snapshot = ?, "
                            + "prescription_list_version = ? WHERE id = ?",
                    list.patientId(), row.department(), list.hospitalizationId(), list.status(), content, snapshot,
                    list.version(), existing.getFirst().id());
        }
    }

    private void putEpisodeCard(HandoverService.Row row, CardInput input, String content) {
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
                row.id(), row.revision(), episode.id());
        if (existing.isEmpty()) {
            if ("PPR".equalsIgnoreCase(input.inclusionReason().trim())
                    || "TASK".equalsIgnoreCase(input.inclusionReason().trim())) {
                throw new HandoverFailure(422, "BUSINESS_RULE",
                        "Причини ППР і завдання встановлюються лише відповідним серверним джерелом.");
            }
            jdbc.update("INSERT INTO handover_patient_snapshots (id, handover_id, revision, episode_id, patient_id, "
                            + "department_id, hospitalization_id, episode_version, episode_status, ward, bed, inclusion_reason, content) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", UUID.randomUUID(), row.id(), row.revision(),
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
                    UUID episodeId = rs.getObject("episode_id", UUID.class);
                    UUID listId = rs.getObject("prescription_list_id", UUID.class);
                    ListInfo info = listInfo(listId);
                    String patientName = info.patientName() != null ? info.patientName() : patientName(episodeId);
                    return new Card(snapshot, episodeId, listId, info.documentName(), info.status(),
                            rs.getString("prescription_snapshot"), rs.getLong("patient_id"), patientName,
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
                        "UNAVAILABLE", "Ручні дані. Не автоматична статистика чи гарантія повноти МІС."), id, revision);
        if (rows.isEmpty()) {
            throw new HandoverFailure(404, "NOT_FOUND", "Ручний резерв не засвідчено.");
        }
        return rows.getFirst();
    }

    private ListInfo listInfo(UUID listId) {
        if (listId == null) {
            return new ListInfo(null, null, null);
        }
        HandoverPrescriptionDirectory directory = prescriptions.get();
        if (directory == null) {
            return new ListInfo(null, null, null);
        }
        try {
            return directory.load(listId).map(list -> new ListInfo(list.patientName(), list.documentName(), list.status()))
                    .orElse(new ListInfo(null, null, null));
        } catch (RuntimeException unavailable) {
            return new ListInfo(null, null, null);
        }
    }

    private record ListInfo(String patientName, String documentName, String status) {}

    private String patientName(UUID episodeId) {
        if (episodeId == null) {
            return null;
        }
        HandoverEpisodeReader port = episodes.get();
        if (port == null) {
            return null;
        }
        try {
            return port.find(episodeId).map(HandoverEpisodeReader.Episode::patientName).orElse(null);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private void outgoing(HandoverService.Actor actor, HandoverService.Row row) {
        if (!core.mayActAsOutgoing(actor, row)) {
            throw new HandoverFailure(403, "FORBIDDEN", "Зміст засвідчує призначений лікар, який здає зміну.");
        }
    }

    private void incoming(HandoverService.Actor actor, HandoverService.Row row) {
        if (!"AWAITING_ACCEPTANCE".equals(row.status())) {
            throw new HandoverFailure(422, "BUSINESS_RULE", "Редакція ще не очікує прийняття.");
        }
        if (!core.mayActAsIncoming(actor, row)) {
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
