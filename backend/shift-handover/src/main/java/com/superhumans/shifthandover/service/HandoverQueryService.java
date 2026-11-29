package com.superhumans.shifthandover.service;

import com.superhumans.entity.core.User;
import com.superhumans.handovercontract.HandoverEpisodeReader;
import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import com.superhumans.repository.core.UserRepository;
import com.superhumans.shifthandover.domain.DailyShift;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Scope-checked, read-only list/current/progress queries. Never creates a handover or refreshes live sources. */
public final class HandoverQueryService {
    public record BlockingReason(String code, String message) {}
    public record ReviewProgress(int totalCards, int reviewedCards, int unreviewedCards, boolean sourceAcknowledged) {}
    public record DataFreshness(String status, boolean manual, String sourceType, int contentVersion,
            Integer sourceRevision, UUID sourceAttestationId, Instant attestedAt, Instant frozenAt, String note) {}
    public record Progress(List<String> allowedActions, List<BlockingReason> blockingReasons,
            ReviewProgress reviewProgress, DataFreshness dataFreshness, int pendingSourceChanges) {}
    public record CurrentHandover(HandoverService.View handover, String role, Progress progress,
            DailyShift shift, boolean noImplicitCreation) {}
    public record ListPage(List<HandoverService.Result> items, long total, int page, int size) {}
    public record HistoryEvent(UUID id, UUID handoverId, int revision, long actorId, String actorRole,
            String action, String reason, Instant occurredAt) {}
    public record HistoryPage(List<HistoryEvent> items, long total, int page, int size) {}
    public record Operations(UUID departmentId, Instant measuredAt, long handovers, long incomplete,
            long pendingSourceChanges, long openTasks, long pendingNotifications, long failedNotifications,
            String clinicalCoverage, String overdueRule) {}
    public record Capabilities(UUID departmentId, boolean canCreate, boolean canChangePpr) {}
    public record AcceptanceBrief(List<String> specialAttentionPatients, List<String> unresolvedProblems,
            List<String> incompleteOrders, List<String> nextShiftTasks, List<String> monitoringPatients,
            List<String> plannedEvacuations) {}
    /**
     * Reverse read for the prescription list screen: the list stays the single source of clinical work,
     * the handover module only reports which shift handovers included it. {@code handoverId == null}
     * means the list exists and is mapped, but no handover has included it yet.
     */
    public record PrescriptionListHandover(UUID prescriptionListId, Long misDepartmentId, UUID departmentId,
            String departmentName, int handovers, UUID handoverId, String status, LocalDate incomingDate,
            Instant submittedAt, Instant acceptedAt, String outgoingDoctor, String incomingDoctor, String role,
            Instant measuredAt) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Supplier<HandoverEpisodeReader> episodes;
    private final Supplier<HandoverPrescriptionDirectory> prescriptions;
    private final UserRepository users;

    public HandoverQueryService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock) {
        this(core, jdbc, tx, clock, () -> null, () -> null, null);
    }

    public HandoverQueryService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            Supplier<HandoverEpisodeReader> episodes) {
        this(core, jdbc, tx, clock, episodes, () -> null, null);
    }

    public HandoverQueryService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            Supplier<HandoverEpisodeReader> episodes,
            Supplier<HandoverPrescriptionDirectory> prescriptions) {
        this(core, jdbc, tx, clock, episodes, prescriptions, null);
    }

    public HandoverQueryService(HandoverService core, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
            Supplier<HandoverEpisodeReader> episodes,
            Supplier<HandoverPrescriptionDirectory> prescriptions,
            UserRepository users) {
        this.core = core;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.episodes = episodes;
        this.prescriptions = prescriptions;
        this.users = users;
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

    /**
     * Compact handover strip for the prescription list screen (hybrid decision: the module stays the
     * working surface, the list only mirrors it). Empty means the caller has no handover scope for the
     * list's mapped department, or the list's MIS department is not mapped to a handover department;
     * it never means "no handover exists" — that case returns a strip with a null handover id.
     */
    public Optional<PrescriptionListHandover> forPrescriptionList(HandoverService.Actor actor, UUID listId) {
        if (listId == null) {
            throw failure(400, "VALIDATION_ERROR", "Вкажіть листок призначень.");
        }
        HandoverPrescriptionDirectory directory = prescriptions.get();
        if (directory == null) {
            throw failure(503, "HANDOVER_SOURCES_UNAVAILABLE", "Джерело листків призначень недоступне.");
        }
        return tx.execute(status -> {
            var list = directory.load(listId).orElse(null);
            if (list == null) {
                throw failure(404, "NOT_FOUND", "Листок призначень не знайдено.");
            }
            Long misDepartmentId = list.departmentId();
            UUID departmentId = misDepartmentId == null ? null : jdbc.query(
                    "SELECT department_id FROM handover_departments WHERE mis_department_id = ?",
                    (rs, index) -> rs.getObject(1, UUID.class), misDepartmentId).stream().findFirst().orElse(null);
            if (departmentId == null || !core.departmentAccess(actor, departmentId)) {
                return Optional.<PrescriptionListHandover>empty();
            }
            String departmentName = jdbc.query("SELECT name FROM handover_departments WHERE department_id = ?",
                    (rs, index) -> rs.getString(1), departmentId).stream().findFirst().orElse(null);
            var rows = jdbc.query("SELECT h.id, h.status, h.incoming_date, h.outgoing_doctor_id, "
                            + "COALESCE(h.current_incoming_doctor_id, h.incoming_doctor_id), h.revision, h.created_at "
                            + "FROM handovers h JOIN handover_patient_snapshots p ON p.handover_id = h.id "
                            + "AND p.revision = h.revision WHERE p.prescription_list_id = ? "
                            + "ORDER BY h.incoming_date DESC, h.created_at DESC, h.id",
                    (rs, index) -> new ListHandoverRow(rs.getObject(1, UUID.class), rs.getString(2),
                            rs.getDate(3).toLocalDate(), rs.getLong(4), rs.getLong(5), rs.getInt(6),
                            rs.getTimestamp(7).toInstant()), listId);
            if (rows.isEmpty()) {
                return Optional.of(new PrescriptionListHandover(listId, misDepartmentId, departmentId,
                        departmentName, 0, null, null, null, null, null, null, null, null, clock.instant()));
            }
            ListHandoverRow latest = rows.getFirst();
            var handoverRow = core.row(latest.id(), false);
            String role = core.mayActAsIncoming(actor, handoverRow) ? "INCOMING"
                    : core.mayActAsOutgoing(actor, handoverRow) ? "OUTGOING" : "OBSERVER";
            var names = names(Set.copyOf(List.of(latest.outgoing(), latest.incoming())));
            return Optional.of(new PrescriptionListHandover(listId, misDepartmentId, departmentId,
                    departmentName, rows.size(), latest.id(), latest.status(), latest.date(),
                    confirmationAt(latest.id(), latest.revision(), "OUTGOING"),
                    confirmationAt(latest.id(), latest.revision(), "INCOMING"),
                    names.get(latest.outgoing()), names.get(latest.incoming()), role, clock.instant()));
        });
    }

    private record ListHandoverRow(UUID id, String status, LocalDate date, long outgoing, long incoming,
            int revision, Instant createdAt) {}

    /** The strip never invents a confirmation time; a missing confirmation stays null. */
    private Instant confirmationAt(UUID handoverId, int revision, String side) {
        List<Timestamp> values = jdbc.query("SELECT MAX(confirmed_at) FROM handover_confirmations "
                        + "WHERE handover_id = ? AND revision = ? AND side = ?",
                (rs, index) -> rs.getTimestamp(1), handoverId, revision, side);
        if (values.isEmpty() || values.getFirst() == null) {
            return null;
        }
        return values.getFirst().toInstant();
    }

    /** Names come from the local user directory only; an unavailable directory keeps ids without inventing names. */
    private Map<Long, String> names(Set<Long> ids) {
        Map<Long, String> found = new HashMap<>();
        if (users == null || ids.isEmpty()) {
            return found;
        }
        try {
            for (User user : users.findAllById(ids)) {
                if (user.getFullName() != null && !user.getFullName().isBlank()) {
                    found.put(user.getId(), user.getFullName());
                }
            }
        } catch (RuntimeException unavailable) {
            // Keep the ids only; never invent a name.
        }
        return found;
    }

    /** Backward-compatible page-only overload; no patient/doctor narrowing. */
    public ListPage list(HandoverService.Actor actor, UUID departmentId, LocalDate from, LocalDate to,
            String status, int page, int size) {
        return list(actor, departmentId, from, to, status, null, null, null, null, page, size);
    }

    public ListPage list(HandoverService.Actor actor, UUID departmentId, LocalDate from, LocalDate to,
            String status, Long outgoingDoctorId, Long incomingDoctorId, Long patientId, UUID episodeId,
            int page, int size) {
        if (departmentId == null || page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE
                || from != null && to != null && to.isBefore(from)
                || outgoingDoctorId != null && outgoingDoctorId <= 0
                || incomingDoctorId != null && incomingDoctorId <= 0
                || patientId != null && patientId <= 0
                || status != null && !List.of("DRAFT", "READY_TO_SUBMIT", "AWAITING_ACCEPTANCE", "RETURNED", "COMPLETED")
                        .contains(status)) {
            throw failure(400, "VALIDATION_ERROR", "Некоректні фільтри або параметри сторінки.");
        }
        return tx.execute(txStatus -> {
            if (!core.departmentAccess(actor, departmentId)) {
                throw notFound();
            }
            String filters = "department_id = ? AND (CAST(? AS DATE) IS NULL OR incoming_date >= CAST(? AS DATE)) "
                    + "AND (CAST(? AS DATE) IS NULL OR incoming_date <= CAST(? AS DATE)) "
                    + "AND (CAST(? AS VARCHAR) IS NULL OR status = CAST(? AS VARCHAR)) "
                    + "AND (CAST(? AS BIGINT) IS NULL OR outgoing_doctor_id = CAST(? AS BIGINT)) "
                    + "AND (CAST(? AS BIGINT) IS NULL OR COALESCE(current_incoming_doctor_id, incoming_doctor_id) = CAST(? AS BIGINT)) "
                    + "AND (CAST(? AS BIGINT) IS NULL OR EXISTS (SELECT 1 FROM handover_patient_snapshots p "
                    + "WHERE p.handover_id = handovers.id AND p.revision = handovers.revision "
                    + "AND p.patient_id = CAST(? AS BIGINT))) "
                    + "AND (CAST(? AS UUID) IS NULL OR EXISTS (SELECT 1 FROM handover_patient_snapshots p "
                    + "WHERE p.handover_id = handovers.id AND p.revision = handovers.revision "
                    + "AND p.episode_id = CAST(? AS UUID)))";
            var params = new ArrayList<Object>();
            params.add(departmentId);
            params.add(from); params.add(from); params.add(to); params.add(to);
            params.add(status); params.add(status);
            params.add(outgoingDoctorId); params.add(outgoingDoctorId);
            params.add(incomingDoctorId); params.add(incomingDoctorId);
            params.add(patientId); params.add(patientId);
            params.add(episodeId); params.add(episodeId);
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

    public Capabilities capabilities(HandoverService.Actor actor, UUID departmentId) {
        return tx.execute(status -> {
            if (departmentId == null || !core.departmentAccess(actor, departmentId)) {
                throw notFound();
            }
            return new Capabilities(departmentId,
                    "ADMINISTRATOR".equals(actor.role())
                            || "HEAD_OF_DEPARTMENT".equals(actor.role()) && core.member(actor.id(), departmentId, false)
                            || "DOCTOR".equals(actor.role()) && core.member(actor.id(), departmentId, true),
                    List.of("DOCTOR", "HEAD_OF_DEPARTMENT").contains(actor.role()));
        });
    }

    /** Local evidence counts only; no clinical source population or timing threshold is invented. */
    public Operations operations(HandoverService.Actor actor, UUID departmentId) {
        return tx.execute(status -> {
            if (departmentId == null || !core.departmentAccess(actor, departmentId)) {
                throw notFound();
            }
            long total = jdbc.queryForObject("SELECT COUNT(*) FROM handovers WHERE department_id = ?",
                    Long.class, departmentId);
            long incomplete = jdbc.queryForObject("SELECT COUNT(*) FROM handovers WHERE department_id = ? "
                    + "AND status <> 'COMPLETED'", Long.class, departmentId);
            long pending = jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_changes c JOIN handovers h "
                    + "ON h.id = c.handover_id AND h.revision = c.revision WHERE h.department_id = ? AND c.status = 'PENDING'",
                    Long.class, departmentId);
            long tasks = jdbc.queryForObject("SELECT COUNT(*) FROM handover_tasks t JOIN handovers h ON h.id = t.handover_id "
                    + "WHERE h.department_id = ? AND t.status NOT IN ('COMPLETED','CANCELLED')", Long.class, departmentId);
            long pendingNotifications = notificationCount(departmentId, "PENDING");
            long failedNotifications = notificationCount(departmentId, "FAILED");
            return new Operations(departmentId, clock.instant(), total, incomplete, pending, tasks,
                    pendingNotifications, failedNotifications, "UNAVAILABLE", "RULE_NOT_CONFIGURED");
        });
    }

    private long notificationCount(UUID departmentId, String status) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM handover_notifications n JOIN handover_events e ON e.id = n.event_id "
                + "JOIN handovers h ON h.id = e.handover_id WHERE h.department_id = ? AND n.status = ?",
                Long.class, departmentId, status);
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
    /** Six acceptance focus lists required by the memo; computed from the frozen revision, not invented. */
    public AcceptanceBrief acceptanceBrief(HandoverService.Actor actor, UUID id) {
        return tx.execute(status -> {
            var row = core.row(id, false);
            core.access(actor, row);
            var cards = jdbc.query("SELECT patient_id, episode_id, prescription_list_id, inclusion_reason, content "
                            + "FROM handover_patient_snapshots WHERE handover_id = ? AND revision = ? "
                            + "ORDER BY patient_id, episode_id",
                    (rs, index) -> new Object[] {rs.getLong(1), rs.getObject(2, UUID.class),
                            rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5)},
                    id, row.revision());
            var special = new ArrayList<String>();
            var unresolved = new ArrayList<String>();
            var incomplete = new ArrayList<String>();
            var monitoring = new ArrayList<String>();
            var evacuations = new ArrayList<String>();
            for (Object[] card : cards) {
                long patientId = (Long) card[0];
                UUID episodeId = (UUID) card[1];
                UUID listId = (UUID) card[2];
                String inclusion = (String) card[3];
                var content = HandoverClinicalContent.decode((String) card[4]);
                String patient = patientLabel(episodeId, listId, patientId);
                if ("PPR".equalsIgnoreCase(inclusion == null ? "" : inclusion.trim())
                        || "APPLICABLE".equals(content.get("attentionApplicability"))) {
                    special.add(patient);
                }
                if (!blank(content.get("unresolved"))) {
                    unresolved.add(patient + ": " + content.get("unresolved"));
                }
                for (var order : HandoverClinicalContent.decodeList(content.get("unscheduledOrders"))) {
                    if (blank(text(order.get("performedAt"))) || !blank(text(order.get("followUp")))) {
                        incomplete.add(patient + ": " + text(order.get("order")));
                    }
                }
                if ("APPLICABLE".equals(content.get("reconstructionApplicability"))
                        || !blank(content.get("monitoring"))) {
                    monitoring.add(patient);
                }
                if ("APPLICABLE".equals(content.get("evacuationApplicability"))) {
                    evacuations.add(patient + (blank(content.get("evacuationDate")) ? ""
                            : " · " + content.get("evacuationDate")));
                }
            }
            var tasks = jdbc.query("SELECT action FROM handover_tasks WHERE handover_id = ? "
                            + "AND status NOT IN ('COMPLETED','CANCELLED') ORDER BY due_at NULLS LAST, task_id",
                    (rs, index) -> rs.getString(1), id);
            return new AcceptanceBrief(List.copyOf(special), List.copyOf(unresolved), List.copyOf(incomplete),
                    List.copyOf(tasks), List.copyOf(monitoring), List.copyOf(evacuations));
        });
    }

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

        boolean outgoing = core.mayActAsOutgoing(actor, row);
        boolean incoming = core.mayActAsIncoming(actor, row);
        boolean assignmentAdmin = "ADMINISTRATOR".equals(actor.role())
                || "HEAD_OF_DEPARTMENT".equals(actor.role()) && core.member(actor.id(), row.department(), false)
                || "DOCTOR".equals(actor.role()) && core.member(actor.id(), row.department(), true);
        boolean editable = List.of("DRAFT", "RETURNED", "READY_TO_SUBMIT").contains(row.status());
        boolean completeness = completeness(row);
        boolean awaiting = "AWAITING_ACCEPTANCE".equals(row.status());
        if ("COMPLETED".equals(row.status()) && assignmentAdmin) {
            allowed.add("NEXT_SHIFT");
        }
        int pendingSourceChanges = jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_changes "
                + "WHERE handover_id = ? AND revision = ? AND status = 'PENDING'", Integer.class, id, row.revision());

        if (row.noShow()) {
            issues.add(new BlockingReason("HANDOVER_RECIPIENT_UNRESOLVED",
                    "Зафіксовано неприбуття. Потрібне перепризначення приймача."));
        }
        if (!completeness && editable) {
            issues.add(new BlockingReason("HANDOVER_COMPLETENESS_REQUIRED", "Потрібні підсумок і погоджений склад карток."));
        }
        if (pendingSourceChanges > 0) {
            issues.add(new BlockingReason("HANDOVER_SOURCE_CHANGED",
                    "Є неопрацьовані зміни джерела (" + pendingSourceChanges
                            + "). Застосуйте або явно відхиліть їх перед здачею/прийняттям."));
        }
        if (editable && pendingSourceChanges > 0 && outgoing) {
            allowed.add("SOURCE_CHANGE_RESOLVE");
        }

        if (outgoing && editable) {
            allowed.add("EDIT");
            if (checkReady(actor, row, issues)) {
                allowed.add("READY");
            }
        }
        if ("READY_TO_SUBMIT".equals(row.status()) && outgoing) {
            int before = issues.size();
            checkSources(actor, row, "SUBMIT", issues);
            if (checkCompleteness(row, issues) && issues.size() == before && pendingSourceChanges == 0) {
                allowed.add("SUBMIT");
            }
        }
        if (awaiting && incoming) {
            if (!row.noShow()) {
                var acceptIssues = new ArrayList<BlockingReason>();
                checkSources(actor, row, "ACCEPT", acceptIssues);
                issues.addAll(acceptIssues);
                if (acceptIssues.isEmpty() && pendingSourceChanges == 0) {
                    allowed.add("ACCEPT");
                }
            }
        }
        if (awaiting && incoming) {
            allowed.add("RETURN");
        }
        if (awaiting && outgoing) {
            allowed.add("WITHDRAW");
        }
        if (awaiting && outgoing && !row.noShow()) {
            allowed.add("NO_SHOW");
        }
        if (awaiting && assignmentAdmin) {
            allowed.add("RECIPIENT_ASSIGN");
        }
        if (incoming) {
            allowed.add("REVIEW");
            if (currentAttestation != null) {
                allowed.add("SOURCE_ACK");
            }
        }
        // Existing completed handovers can receive separate, explicitly authorized amendments; primary stays immutable.
        if ("COMPLETED".equals(row.status()) && outgoing) {
            allowed.add("AMEND");
        }
        if ("COMPLETED".equals(row.status()) && incoming) {
            allowed.add("AMEND_ACK");
        }

        // Read-only query never emits a fake source refresh.
        String freshness;
        if (pendingSourceChanges > 0) {
            freshness = "PENDING_SOURCE_CHANGE";
        } else if (currentAttestation == null) {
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
                issues.stream().distinct().toList(), progress, data, pendingSourceChanges);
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

    private String patientLabel(UUID episodeId, UUID listId, long patientId) {
        HandoverPrescriptionDirectory directory = prescriptions.get();
        if (listId != null && directory != null) {
            try {
                String name = directory.load(listId).map(HandoverPrescriptionDirectory.ListSnapshot::patientName)
                        .orElse(null);
                if (name != null && !name.isBlank()) {
                    return "Пацієнт № " + patientId + " — " + name;
                }
            } catch (RuntimeException unavailable) {
                // Keep the number-only label; never invent a name.
            }
        }
        if (episodeId != null) {
            HandoverEpisodeReader reader = episodes.get();
            if (reader != null) {
                try {
                    String name = reader.find(episodeId).map(HandoverEpisodeReader.Episode::patientName).orElse(null);
                    if (name != null && !name.isBlank()) {
                        return "Пацієнт № " + patientId + " — " + name;
                    }
                } catch (RuntimeException unavailable) {
                    // Keep the number-only label; never invent a name.
                }
            }
        }
        return "Пацієнт № " + patientId;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static HandoverFailure failure(int status, String code, String message) {
        return new HandoverFailure(status, code, message);
    }

    private static HandoverFailure notFound() {
        return failure(404, "NOT_FOUND", "Передачу не знайдено.");
    }
}
