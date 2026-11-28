package com.superhumans.shifthandover.service;

import com.superhumans.handovercontract.HandoverEpisodeReader;
import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Explicit manual-reserve verification, NOT an automatic MIS watermark or
 * complete automatic roster. No attestation means no confirmation.
 */
public final class ManualHandoverSourceGuard implements HandoverSourceGuard {
    private final JdbcTemplate jdbc;
    private final Supplier<HandoverEpisodeReader> reader;
    private final Supplier<HandoverPrescriptionDirectory> prescriptions;

    public ManualHandoverSourceGuard(JdbcTemplate jdbc, Supplier<HandoverEpisodeReader> reader) {
        this(jdbc, reader, () -> null);
    }

    public ManualHandoverSourceGuard(JdbcTemplate jdbc, Supplier<HandoverEpisodeReader> reader,
            Supplier<HandoverPrescriptionDirectory> prescriptions) {
        this.jdbc = jdbc;
        this.reader = reader;
        this.prescriptions = prescriptions;
    }

    @Override
    public void verify(UUID id, int revision, String operation, long actorId) {
        UUID attestation = jdbc.queryForObject("SELECT source_attestation_id FROM handovers WHERE id = ?", UUID.class, id);
        Integer epoch = jdbc.queryForObject("SELECT assignment_epoch FROM handovers WHERE id = ?", Integer.class, id);
        if (attestation == null) {
            throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE",
                    "Автоматичні джерела недоступні. Потрібен явний ручний резерв із походженням та причиною.");
        }
        Boolean current = jdbc.queryForObject("SELECT COUNT(*) > 0 FROM handover_source_attestations s "
                + "JOIN handovers h ON h.id = s.handover_id WHERE s.id = ? AND s.handover_id = ? "
                + "AND s.revision = ? AND s.content_version = h.content_version", Boolean.class, attestation, id, revision);
        if (!Boolean.TRUE.equals(current)) {
            throw new HandoverFailure(409, "HANDOVER_SOURCE_CHANGED", "Ручний резерв застарів. Потрібне повторне засвідчення.");
        }
        var cards = jdbc.queryForList("SELECT * FROM handover_patient_snapshots WHERE handover_id = ? AND revision = ?", id, revision);
        java.time.LocalDate handoverDate = jdbc.queryForObject("SELECT incoming_date FROM handovers WHERE id = ?",
                java.time.LocalDate.class, id);
        Boolean noIssues = jdbc.queryForObject("SELECT no_issues FROM handover_revisions "
                + "WHERE handover_id = ? AND revision = ?", Boolean.class, id, revision);
        if (cards.isEmpty() != Boolean.TRUE.equals(noIssues)) {
            throw new HandoverFailure(422, "BUSINESS_RULE", "Узгодьте склад карток і явну відмітку відсутності питань.");
        }
        for (var card : cards) {
            UUID listId = (UUID) card.get("prescription_list_id");
            if (listId != null) {
                HandoverClinicalContent.requireComplete((String) card.get("content"),
                        (String) card.get("inclusion_reason"), handoverDate);
                verifyPrescriptionList(card, listId);
                continue;
            }
            HandoverClinicalContent.requireComplete((String) card.get("content"),
                    (String) card.get("inclusion_reason"), handoverDate);
            HandoverEpisodeReader port = reader.get();
            if (port == null) {
                throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE", "Перевірка епізодів недоступна.");
            }
            var episode = read(port, (UUID) card.get("episode_id"));
            if (episode == null || !Objects.equals(episode.departmentId(), card.get("department_id"))
                    || episode.patientId() != ((Number) card.get("patient_id")).longValue()
                    || episode.version() != ((Number) card.get("episode_version")).intValue()
                    || !Objects.equals(episode.hospitalizationId(), card.get("hospitalization_id"))
                    || !Objects.equals(episode.status(), card.get("episode_status"))) {
                throw new HandoverFailure(409, "HANDOVER_SOURCE_CHANGED",
                        "Дані епізоду змінилися. Потрібна актуалізація та нова здача.");
            }
            if ("ACCEPT".equals(operation)) {
                var reviews = jdbc.query("SELECT reviewed FROM handover_patient_reviews WHERE snapshot_id = ? "
                                + "AND actor_id = ? AND assignment_epoch = ? ORDER BY aggregate_version DESC",
                        (rs, index) -> rs.getBoolean(1), card.get("id"), actorId, epoch);
                if (reviews.isEmpty() || !reviews.getFirst()) {
                    throw new HandoverFailure(422, "HANDOVER_REVIEW_REQUIRED",
                            "Особисто перегляньте всі картки цієї редакції.");
                }
            }
        }
        if ("ACCEPT".equals(operation) && !Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT COUNT(*) > 0 FROM handover_recipient_source_acks "
                        + "WHERE attestation_id = ? AND actor_id = ? AND assignment_epoch = ?",
                Boolean.class, attestation, actorId, epoch))) {
            throw new HandoverFailure(422, "HANDOVER_MANUAL_ACK_REQUIRED",
                    "Підтвердьте ознайомлення з походженням і обмеженнями ручного резерву.");
        }
    }

    private void verifyPrescriptionList(java.util.Map<String, Object> card, UUID listId) {
        HandoverPrescriptionDirectory directory = prescriptions.get();
        if (directory == null) {
            throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE",
                    "Джерело листків лікарських призначень недоступне.");
        }
        HandoverPrescriptionDirectory.ListSnapshot list;
        try {
            list = directory.load(listId).orElse(null);
        } catch (RuntimeException unavailable) {
            throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE",
                    "Джерело листків лікарських призначень тимчасово недоступне.");
        }
        if (list == null || "Finished".equals(list.status())) {
            throw new HandoverFailure(409, "HANDOVER_SOURCE_CHANGED",
                    "Листок лікарських призначень завершено або недоступний. Потрібна нова редакція.");
        }
        Number stored = (Number) card.get("prescription_list_version");
        if (stored == null || stored.intValue() != list.version()) {
            throw new HandoverFailure(409, "HANDOVER_SOURCE_CHANGED",
                    "Листок лікарських призначень змінився. Оновіть картку перед здачею.");
        }
    }

    static HandoverEpisodeReader.Episode read(HandoverEpisodeReader reader, UUID id) {
        try {
            return reader.find(id).orElse(null);
        } catch (RuntimeException unavailable) {
            throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE", "Джерело епізодів тимчасово недоступне.");
        }
    }
}
