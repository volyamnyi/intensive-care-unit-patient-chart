package com.superhumans.shifthandover.service;

import com.superhumans.shifthandover.domain.DailyShift;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Scope-checked, read-only list/current/progress queries. Never creates a handover or refreshes live sources. */
public final class HandoverQueryService {
    public record BlockingReason(String code, String message) {}
    public record ReviewProgress(int totalCards, int reviewedCards, int unreviewedCards, boolean sourceAcknowledged) {}
    public record DataFreshness(String status, boolean manual, String sourceType, int contentVersion,
            Integer sourceRevision, UUID sourceAttestationId, Instant attestedAt, Instant frozenAt, String note) {}
    public record Progress(List<String> allowedActions, List<BlockingReason> blockingReasons,
            ReviewProgress reviewProgress, DataFreshness dataFreshness) {}
    public record CurrentHandover(HandoverService.View handover, String role, Progress progress,
            DailyShift shift, boolean noImplicitCreation) {}
    public record ListPage(List<HandoverService.Result> items, long total, int page, int size) {}
    public record HistoryEvent(UUID id, UUID handoverId, int revision, long actorId, String actorRole,
            String action, String reason, Instant occurredAt) {}
    public record HistoryPage(List<HistoryEvent> items, long total, int page, int size) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    public HandoverQueryService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
    }

    /** Empty means no handover in the current 08:00 Europe/Kyiv shift, not permission to create one. */
    public Optional<CurrentHandover> current(HandoverService.Actor actor, UUID departmentId) {
        if (departmentId == null) {
            throw failure(400, "VALIDATION_ERROR", "Вкажіть відділення.");
        }
        return tx.execute(status -> {
            if (!core.departmentAccess(actor, departmentId)) {
                throw notFound();
            }
            var shift = DailyShift.containing(clock.instant());
            var ids = jdbc.query("SELECT id FROM handovers WHERE department_id = ? AND incoming_date = ? "
                            + "ORDER BY CASE status WHEN 'COMPLETED' THEN 1 WHEN 'FAILED' THEN 1 ELSE 0 END, "
                            + "created_at DESC, id LIMIT 1", (rs, index) -> rs.getObject(1, UUID.class),
                    departmentId, shift.date());
            if (ids.isEmpty()) {
                return Optional.empty();
            }
            UUID id = ids.getFirst();
            var row = core.row(id, false);
            core.access(actor, row);
            return Optional.of(new CurrentHandover(view(id, row), actor.role(), buildProgress(actor, id), shift, true));
        });
    }

    public ListPage list(HandoverService.Actor actor, UUID departmentId, LocalDate from, LocalDate to,
            String status, int page, int size) {
        if (departmentId == null || page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE
                || from != null && to != null && to.isBefore(from)) {
            throw failure(400, "VALIDATION_ERROR", "Некоректні фільтри або параметри сторінки.");
        }
        return tx.execute(txStatus -> {
            if (!core.departmentAccess(actor, departmentId)) {
                throw notFound();
            }
            String filters = "department_id = ? AND (CAST(? AS DATE) IS NULL OR incoming_date >= CAST(? AS DATE)) "
                    + "AND (CAST(? AS DATE) IS NULL OR incoming_date <= CAST(? AS DATE)) "
                    + "AND (CAST(? AS VARCHAR) IS NULL OR status = CAST(? AS VARCHAR))";
            var params = new ArrayList<Object>();
            params.add(departmentId);
            params.add(from); params.add(from); params.add(to); params.add(to);
            params.add(status); params.add(status);
            // Scope was checked explicitly above; no caller-controlled SQL is accepted.
            long total = jdbc.queryForObject("SELECT COUNT(*) FROM handovers WHERE " + filters, Long.class, params.toArray());
            var queryParams = new ArrayList<>(params);
            queryParams.add(size); queryParams.add(page * size);
            var items = jdbc.query("SELECT id, version, revision, status FROM handovers WHERE " + filters
                            + " ORDER BY incoming_date DESC, created_at DESC, id LIMIT ? OFFSET ?",
                    (rs, index) -> new HandoverService.Result(rs.getObject(1, UUID.class), rs.getInt(2),
                            rs.getInt(3), rs.getString(4)), queryParams.toArray());
            return new ListPage(List.copyOf(items), total, page, size);
        });
    }

    public Progress progress(HandoverService.Actor actor, UUID id) {
        return tx.execute(status -> {
            var row = core.row(id, false);
            core.access(actor, row);
            return buildProgress(actor, id);
        });
    }

    public HistoryPage history(HandoverService.Actor actor, UUID id, int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw failure(400, "VALIDATION_ERROR", "Некоректні параметри сторінки.");
        }
        return tx.execute(status -> {
            core.access(actor, core.row(id, false));
            long total = jdbc.queryForObject("SELECT COUNT(*) FROM handover_events WHERE handover_id = ?", Long.class, id);
            var items = jdbc.query("SELECT id, handover_id, revision, actor_id, actor_role, action, reason, occurred_at "
                            + "FROM handover_events WHERE handover_id = ? ORDER BY occurred_at, id LIMIT ? OFFSET ?",
                    (rs, index) -> new HistoryEvent(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                            rs.getInt(3), rs.getLong(4), rs.getString(5), rs.getString(6), rs.getString(7),
                            rs.getTimestamp(8).toInstant()), id, size, page * size);
            return new HistoryPage(List.copyOf(items), total, page, size);
        });
    }

    /** Called inside an active transaction after access has been checked. */
    private Progress buildProgress(HandoverService.Actor actor, UUID id) {
        var row = core.row(id, false);
        var issues = new ArrayList<BlockingReason>();
        var allowed = new ArrayList<String>();
        var revision = jdbc.query("SELECT summary, no_issues, frozen_at, source_attestation_id FROM handover_revisions "
                        + "WHERE handover_id = ? AND revision = ?", (rs, index) -> new RevisionInfo(rs.getString(1),
                        rs.getBoolean(2), rs.getTimestamp(3) == null ? null : rs.getTimestamp(3).toInstant(),
                        rs.getObject(4, UUID.class)), id, row.revision()).getFirst();
        Integer contentVersion = jdbc.queryForObject("SELECT content_version FROM handovers WHERE id = ?", Integer.class, id);
        UUID currentAttestation = jdbc.queryForObject("SELECT source_attestation_id FROM handovers WHERE id = ?", UUID.class, id);
        var attestation = jdbc.query("SELECT revision, content_version, attested_at FROM handover_source_attestations WHERE id = ?",
                (rs, index) -> new AttestationInfo(rs.getInt(1), rs.getInt(2),
                        rs.getTimestamp(3).toInstant()), currentAttestation).stream().findFirst().orElse(null);

        int totalCards = jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots WHERE handover_id = ? AND revision = ?",
                Integer.class, id, row.revision());
        int reviewedCards = jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots p WHERE p.handover_id = ? "
                        + "AND p.revision = ? AND EXISTS (SELECT 1 FROM handover_patient_reviews r WHERE r.snapshot_id = p.id "
                        + "AND r.actor_id = ? AND r.assignment_epoch = ? AND r.reviewed = TRUE AND r.aggregate_version = "
                        + "(SELECT MAX(latest.aggregate_version) FROM handover_patient_reviews latest "
                        + "WHERE latest.snapshot_id = p.id AND latest.actor_id = ? AND latest.assignment_epoch = ?))",
                Integer.class, id, row.revision(), actor.id(), row.assignmentEpoch(), actor.id(), row.assignmentEpoch());
        boolean sourceAck = Boolean.TRUE.equals(jdbc.queryForObject("SELECT COUNT(*) > 0 FROM handover_recipient_source_acks "
                        + "WHERE attestation_id = ? AND actor_id = ? AND assignment_epoch = ?", Boolean.class,
                currentAttestation, actor.id(), row.assignmentEpoch()));
        var progress = new ReviewProgress(totalCards, reviewedCards, totalCards - reviewedCards, sourceAck);

        boolean outgoing = actor.id() == row.outgoing();
        boolean incoming = actor.id() == row.incoming();
        boolean clinical = List.of("DOCTOR", "HEAD_OF_DEPARTMENT").contains(actor.role())
                && core.member(actor.id(), row.department(), false);
        boolean assignmentAdmin = core.member(actor.id(), row.department(), true)
                && List.of("DOCTOR", "HEAD_OF_DEPARTMENT", "ADMINISTRATOR").contains(actor.role());
        boolean editable = List.of("DRAFT", "RETURNED", "READY_TO_SUBMIT").contains(row.status());
        boolean completeness = completeness(row);
        boolean administrative = core.administrative(actor, row, false);
        boolean awaiting = "AWAITING_ACCEPTANCE".equals(row.status());

        if (row.noShow()) {
            issues.add(new BlockingReason("HANDOVER_RECIPIENT_UNRESOLVED",
                    "Зафіксовано неприбуття. Потрібне перепризначення приймача."));
        }
        if (!completeness && editable) {
            issues.add(new BlockingReason("HANDOVER_COMPLETENESS_REQUIRED", "Потрібні підсумок і погоджений склад карток."));
        }

        if (clinical && outgoing && editable) {
            allowed.add("EDIT");
            if (checkReady(actor, row, issues)) {
                allowed.add("READY");
            }
        }
        if ("READY_TO_SUBMIT".equals(row.status()) && ((clinical && outgoing) || administrative)) {
            int before = issues.size();
            checkSources(actor, row, "SUBMIT", issues);
            if (checkCompleteness(row, issues) && issues.size() == before) {
                allowed.add("SUBMIT");
            }
        }
        if (awaiting && (clinical && incoming || administrative)) {
            if (!row.noShow()) {
                var acceptIssues = new ArrayList<BlockingReason>();
                checkSources(actor, row, "ACCEPT", acceptIssues);
                issues.addAll(acceptIssues);
                if (acceptIssues.isEmpty()) {
                    allowed.add("ACCEPT");
                }
            }
        }
        if (awaiting && clinical && incoming) {
            allowed.add("RETURN");
        }
        if (awaiting && clinical && outgoing) {
            allowed.add("WITHDRAW");
        }
        if (awaiting && clinical && outgoing && !row.noShow()) {
            allowed.add("NO_SHOW");
        }
        if (awaiting && assignmentAdmin) {
            allowed.add("RECIPIENT_ASSIGN");
        }
        if (clinical && incoming) {
            allowed.add("REVIEW");
            if (currentAttestation != null) {
                allowed.add("SOURCE_ACK");
            }
        }
        // Existing completed handovers can receive separate, explicitly authorized amendments; primary stays immutable.
        if ("COMPLETED".equals(row.status()) && clinical && outgoing) {
            allowed.add("AMEND");
        }

        // Read-only query never emits a fake source refresh.
        String freshness;
        if (currentAttestation == null) {
            freshness = "UNVERIFIED";
        } else if (revision.frozenAt() != null) {
            freshness = "MANUAL_FROZEN";
        } else if (attestation != null && attestation.contentVersion() == contentVersion
                && attestation.revision() == row.revision()) {
            freshness = "MANUAL_ATTESTED";
        } else {
            freshness = "UNKNOWN";
        }
        var data = new DataFreshness(freshness, true, "MANUAL_FALLBACK", contentVersion,
                attestation == null ? null : attestation.revision(), currentAttestation,
                attestation == null ? null : attestation.attestedAt(), revision.frozenAt(),
                "Лише явно поданий ручний резерв; автоматичне повне покриття й свіжість зовнішніх джерел не гарантуються. "
                        + "CURRENT не використовується без верифікованого джерела; блокування джерел у blockingReasons.");
        return new Progress(allowed.stream().distinct().toList(),
                issues.stream().distinct().toList(), progress, data);
    }

    private boolean checkReady(HandoverService.Actor actor, HandoverService.Row row, List<BlockingReason> issues) {
        int before = issues.size();
        boolean complete = checkCompleteness(row, issues);
        checkSources(actor, row, "READY", issues);
        return complete && issues.size() == before;
    }

    private boolean checkCompleteness(HandoverService.Row row, List<BlockingReason> issues) {
        boolean complete = completeness(row);
        if (!complete) {
            issues.add(new BlockingReason("HANDOVER_COMPLETENESS_REQUIRED", "Потрібні підсумок і погоджений склад карток."));
        }
        return complete;
    }

    private void checkSources(HandoverService.Actor actor, HandoverService.Row row, String operation,
            List<BlockingReason> issues) {
        try {
            core.sourcesVerify(row.id(), row.revision(), operation, actor.id());
        } catch (HandoverFailure failure) {
            issues.add(new BlockingReason(failure.code(), failure.getMessage()));
        }
    }

    private boolean completeness(HandoverService.Row row) {
        Boolean complete = jdbc.queryForObject("SELECT LENGTH(TRIM(summary)) > 0 AND (no_issues = TRUE OR EXISTS "
                + "(SELECT 1 FROM handover_patient_snapshots p WHERE p.handover_id = handover_revisions.handover_id "
                + "AND p.revision = handover_revisions.revision)) FROM handover_revisions "
                + "WHERE handover_id = ? AND revision = ?", Boolean.class, row.id(), row.revision());
        return Boolean.TRUE.equals(complete);
    }

    private HandoverService.View view(UUID id, HandoverService.Row row) {
        return jdbc.query("SELECT summary, no_issues FROM handover_revisions WHERE handover_id = ? AND revision = ?",
                (rs, index) -> new HandoverService.View(row.result(), row.department(), row.date(), row.outgoing(),
                        row.incoming(), rs.getString(1), rs.getBoolean(2), row.originalIncoming(),
                        row.assignmentEpoch(), row.noShow()), id, row.revision()).getFirst();
    }

    private record RevisionInfo(String summary, boolean noIssues, Instant frozenAt, UUID sourceAttestationId) {}
    private record AttestationInfo(int revision, int contentVersion, Instant attestedAt) {}

    private static HandoverFailure failure(int status, String code, String message) {
        return new HandoverFailure(status, code, message);
    }

    private static HandoverFailure notFound() {
        return failure(404, "NOT_FOUND", "Передачу не знайдено.");
    }
}
