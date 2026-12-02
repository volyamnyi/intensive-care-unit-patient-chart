package com.superhumans.shifthandover.service;

import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import com.superhumans.shifthandover.domain.AdministrativeConfirmationPolicy;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Local aggregate transaction boundary; never uses the cross-database chained manager. */
public final class HandoverService {
    public record Actor(long id, String role) {}
    public record Result(UUID id, int version, int revision, String status) {}
    public record View(Result handover, UUID departmentId, LocalDate incomingDate,
            long outgoingDoctorId, long incomingDoctorId, String summary, boolean noIssues,
            long originalIncomingDoctorId, int assignmentEpoch, boolean noShow) {}
    public record Confirmation(String side, long actorId, String actorRole, long replacedDoctorId,
            boolean administrative, String reason, Instant confirmedAt) {}
    public record Revision(int revision, String summary, boolean noIssues, Instant frozenAt,
            List<Confirmation> confirmations) {}
    public record Command(UUID requestKey, int expectedVersion, int revision, String action,
            String summary, boolean noIssues, boolean checklist, boolean administrative, String reason) {}

    record Row(UUID id, UUID department, LocalDate date, long outgoing, long incoming,
            int version, int revision, String status, long originalIncoming, int assignmentEpoch, boolean noShow) {
        Result result() {
            return new Result(id, version, revision, status);
        }
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final HandoverSourceGuard sources;
    private final Supplier<HandoverPrescriptionDirectory> prescriptions;

    public HandoverService(JdbcTemplate jdbc, TransactionTemplate tx, Clock clock, HandoverSourceGuard sources) {
        this(jdbc, tx, clock, sources, () -> null);
    }

    public HandoverService(JdbcTemplate jdbc, TransactionTemplate tx, Clock clock, HandoverSourceGuard sources,
            Supplier<HandoverPrescriptionDirectory> prescriptions) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.sources = sources;
        this.prescriptions = prescriptions;
    }

    /** Creation is an explicit assignment action, not a client-selected clinical scope. */
    public Result create(Actor actor, UUID department, LocalDate date, long outgoing, long incoming) {
        if (department == null || date == null || outgoing <= 0 || incoming <= 0 || outgoing == incoming) {
            throw failure(400, "VALIDATION_ERROR", "Некоректні параметри зміни.");
        }
        return tx.execute(status -> {
            boolean mayCreate = "ADMINISTRATOR".equals(actor.role())
                    || "HEAD_OF_DEPARTMENT".equals(actor.role()) && member(actor.id(), department, false)
                    || "DOCTOR".equals(actor.role()) && member(actor.id(), department, true);
            if (!mayCreate) {
                throw denied();
            }
            if (!member(outgoing, department, false) || !member(incoming, department, false)) {
                throw failure(422, "BUSINESS_RULE", "Лікарі мають бути призначені до відділення.");
            }
            // The date key exists independently of the draft: an empty day is never a handover.
            ensureDayRow(department, date);
            // A department/date uniqueness constraint is the concurrent-create backstop.
            var existing = jdbc.query("SELECT id FROM handovers WHERE department_id = ? AND incoming_date = ?",
                    (rs, index) -> rs.getObject(1, UUID.class), department, date);
            if (!existing.isEmpty()) {
                throw failure(409, "VERSION_CONFLICT", "Передача для цієї зміни вже існує.");
            }
            UUID id = UUID.randomUUID();
            jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, "
                    + "incoming_doctor_id, revision, status, created_at) VALUES (?, ?, ?, ?, ?, 1, 'DRAFT', ?)",
                    id, department, date, outgoing, incoming, Timestamp.from(clock.instant()));
            jdbc.update("INSERT INTO handover_revisions (handover_id, revision) VALUES (?, 1)", id);
            if (includeActiveListPpr(id, 1, department) > 0) {
                touchContent(id);
            }
            event(actor, id, 1, "CREATE", null);
            return new Result(id, 0, 1, "DRAFT");
        });
    }

    /**
     * Calendar keys are generated ahead of time; a manual creation reuses the same key.
     * A concurrent scheduler is settled by the primary key, never by a second row.
     */
    private void ensureDayRow(UUID department, LocalDate date) {
        Integer present = jdbc.queryForObject("SELECT COUNT(*) FROM handover_days "
                + "WHERE department_id = ? AND incoming_date = ?", Integer.class, department, date);
        if (present != null && present > 0) {
            return;
        }
        try {
            jdbc.update("INSERT INTO handover_days (department_id, incoming_date) VALUES (?, ?)",
                    department, date);
        } catch (org.springframework.dao.DuplicateKeyException concurrent) {
            // Another writer created the same key in its own transaction; the day exists.
        }
    }

    public View get(Actor actor, UUID id) {
        return tx.execute(status -> {
            Row row = row(id, false);
            access(actor, row);
            return jdbc.queryForObject("SELECT summary, no_issues FROM handover_revisions "
                            + "WHERE handover_id = ? AND revision = ?",
                    (rs, index) -> new View(row.result(), row.department(), row.date(), row.outgoing(),
                            row.incoming(), rs.getString(1), rs.getBoolean(2), row.originalIncoming(),
                            row.assignmentEpoch(), row.noShow()), id, row.revision());
        });
    }

    public Result execute(Actor actor, UUID id, Command command) {
        validate(command);
        String hash = hash(command);
        return tx.execute(status -> {
            Row row = row(id, true);
            access(actor, row);
            List<Result> replay = jdbc.query("SELECT payload_hash, result_version, result_revision, result_status "
                            + "FROM handover_commands WHERE handover_id = ? AND actor_id = ? AND request_key = ?",
                    (rs, index) -> {
                        if (!hash.equals(rs.getString(1))) {
                            throw failure(409, "IDEMPOTENCY_CONFLICT", "Ключ запиту вже використано з іншим вмістом.");
                        }
                        return new Result(id, rs.getInt(2), rs.getInt(3), rs.getString(4));
                    }, id, actor.id(), command.requestKey());
            if (!replay.isEmpty()) {
                return replay.getFirst();
            }
            if (row.version() != command.expectedVersion() || row.revision() != command.revision()) {
                throw failure(409, "HANDOVER_REVISION_CHANGED", "Редакція змінилася. Оновіть дані.");
            }
            String next = transition(actor, row, command);
            int revision = row.revision();
            if (List.of("RETURN", "WITHDRAW").contains(command.action())) {
                revision++;
                jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues) "
                        + "SELECT handover_id, ?, summary, no_issues FROM handover_revisions "
                        + "WHERE handover_id = ? AND revision = ?", revision, id, row.revision());
                var cards = jdbc.queryForList("SELECT * FROM handover_patient_snapshots "
                        + "WHERE handover_id = ? AND revision = ?", id, row.revision());
                for (var card : cards) {
                    jdbc.update("INSERT INTO handover_patient_snapshots (id, handover_id, revision, episode_id, "
                            + "patient_id, department_id, hospitalization_id, episode_version, episode_status, ward, bed, "
                            + "inclusion_reason, content, prescription_list_id, prescription_snapshot, prescription_list_version) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                            UUID.randomUUID(), id, revision, card.get("episode_id"), card.get("patient_id"),
                            card.get("department_id"), card.get("hospitalization_id"), card.get("episode_version"),
                            card.get("episode_status"), card.get("ward"), card.get("bed"),
                            card.get("inclusion_reason"), card.get("content"), card.get("prescription_list_id"),
                            card.get("prescription_snapshot"), card.get("prescription_list_version"));
                }
                includeActiveListPpr(id, revision, row.department());
                var pendingChanges = jdbc.queryForList("SELECT source_event_id, prescription_list_id, change_type, created_at "
                        + "FROM handover_source_changes WHERE handover_id = ? AND revision = ? AND status = 'PENDING'",
                        id, row.revision());
                for (var change : pendingChanges) {
                    jdbc.update("INSERT INTO handover_source_changes (id, handover_id, revision, source_event_id, "
                                    + "prescription_list_id, change_type, status, created_at) VALUES (?, ?, ?, ?, ?, ?, 'PENDING', ?)",
                            UUID.randomUUID(), id, revision, change.get("source_event_id"), change.get("prescription_list_id"),
                            change.get("change_type"), change.get("created_at"));
                }
                touchContent(id);
            }
            int changed = jdbc.update("UPDATE handovers SET status = ?, revision = ?, version = version + 1, accepted_at = ? "
                            + "WHERE id = ? AND version = ?", next, revision,
                    "COMPLETED".equals(next) ? Timestamp.from(clock.instant()) : null, id, row.version());
            if (changed != 1) {
                throw failure(409, "VERSION_CONFLICT", "Передача змінилася. Оновіть дані.");
            }
            event(actor, id, row.revision(), command.action(), command.reason());
            Result result = new Result(id, row.version() + 1, revision, next);
            jdbc.update("INSERT INTO handover_commands (handover_id, actor_id, request_key, payload_hash, "
                            + "result_version, result_revision, result_status) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    id, actor.id(), command.requestKey(), hash, result.version(), result.revision(), result.status());
            return result;
        });
    }

    public Revision revision(Actor actor, UUID id, int revision) {
        return tx.execute(status -> {
            access(actor, row(id, false));
            var content = jdbc.query("SELECT summary, no_issues, frozen_at FROM handover_revisions "
                            + "WHERE handover_id = ? AND revision = ?",
                    (rs, index) -> new Revision(revision, rs.getString(1), rs.getBoolean(2),
                            rs.getTimestamp(3) == null ? null : rs.getTimestamp(3).toInstant(), List.of()),
                    id, revision);
            if (content.isEmpty()) {
                throw failure(404, "NOT_FOUND", "Редакцію не знайдено.");
            }
            var confirmations = jdbc.query("SELECT side, actor_id, actor_role, replaced_doctor_id, "
                            + "administrative, reason, confirmed_at FROM handover_confirmations "
                            + "WHERE handover_id = ? AND revision = ? ORDER BY side",
                    (rs, index) -> new Confirmation(rs.getString(1), rs.getLong(2), rs.getString(3),
                            rs.getLong(4), rs.getBoolean(5), rs.getString(6), rs.getTimestamp(7).toInstant()),
                    id, revision);
            Revision value = content.getFirst();
            return new Revision(revision, value.summary(), value.noIssues(), value.frozenAt(), List.copyOf(confirmations));
        });
    }

    private String transition(Actor actor, Row row, Command command) {
        String action = command.action();
        boolean incoming = List.of("ACCEPT", "RETURN").contains(action);
        long assigned = incoming ? row.incoming() : row.outgoing();
        if (command.administrative()) {
            if (!List.of("SUBMIT", "ACCEPT").contains(action) || !administrative(actor, row, true)) {
                throw denied();
            }
            reason(command.reason());
        } else if ("ADMINISTRATOR".equals(actor.role())) {
            // Owner policy: administrator acts without additional authority.
        } else if ("HEAD_OF_DEPARTMENT".equals(actor.role()) && member(actor.id(), row.department(), false)) {
            // Owner policy: head of department acts without additional authority.
        } else if ("DOCTOR".equals(actor.role()) && actor.id() == assigned
                && member(actor.id(), row.department(), false)) {
            // Doctor acts only within the personal assignment.
        } else {
            throw denied();
        }
        switch (action) {
            case "EDIT":
                editable(row);
                jdbc.update("UPDATE handover_revisions SET summary = ?, no_issues = ? "
                                + "WHERE handover_id = ? AND revision = ? AND frozen_at IS NULL",
                        command.summary(), command.noIssues(), row.id(), row.revision());
                touchContent(row.id());
                return "DRAFT";
            case "READY":
                editable(row);
                completeness(row);
                sources.verify(row.id(), row.revision(), action, actor.id());
                return "READY_TO_SUBMIT";
            case "SUBMIT":
                state(row, "READY_TO_SUBMIT");
                completeness(row);
                requireNoPendingSourceChanges(row);
                sources.verify(row.id(), row.revision(), action, actor.id());
                jdbc.update("UPDATE handover_revisions SET frozen_at = ?, source_attestation_id = "
                        + "(SELECT source_attestation_id FROM handovers WHERE id = ?) "
                        + "WHERE handover_id = ? AND revision = ?", Timestamp.from(clock.instant()),
                        row.id(), row.id(), row.revision());
                jdbc.update("INSERT INTO handover_task_snapshots (handover_id, revision, task_id, patient_id, episode_id, "
                                + "prescription_list_id, source, action, due_at, due_condition, responsible, status, reason, risks, task_version, snapshot_json) "
                                + "SELECT handover_id, ?, task_id, patient_id, episode_id, prescription_list_id, source, action, due_at, due_condition, "
                                + "responsible, status, reason, risks, version, action FROM handover_tasks WHERE handover_id = ?",
                        row.revision(), row.id());
                confirm(actor, row, command, assigned, "OUTGOING", command.administrative() || actor.id() != assigned);
                return "AWAITING_ACCEPTANCE";
            case "ACCEPT":
                state(row, "AWAITING_ACCEPTANCE");
                if (row.noShow()) {
                    throw failure(422, "HANDOVER_RECIPIENT_UNRESOLVED",
                            "Зафіксовано неприбуття. Уповноважена особа має призначити приймача.");
                }
                if (!command.checklist()) {
                    throw failure(422, "BUSINESS_RULE", "Підтвердьте контрольний перелік.");
                }
                requireNoPendingSourceChanges(row);
                sources.verify(row.id(), row.revision(), action, actor.id());
                // Required patient-card review verification belongs to the source adapter contract.
                confirm(actor, row, command, assigned, "INCOMING", command.administrative() || actor.id() != assigned);
                return "COMPLETED";
            case "RETURN":
            case "WITHDRAW":
                state(row, "AWAITING_ACCEPTANCE");
                reason(command.reason());
                return "RETURNED";
            default:
                throw failure(400, "VALIDATION_ERROR", "Невідома дія.");
        }
    }

    void sourcesVerify(UUID id, int revision, String operation, long actorId) {
        sources.verify(id, revision, operation, actorId);
    }

    boolean departmentAccess(Actor actor, UUID department) {
        if ("ADMINISTRATOR".equals(actor.role())) {
            return true;
        }
        return List.of("DOCTOR", "HEAD_OF_DEPARTMENT").contains(actor.role())
                && member(actor.id(), department, false);
    }

    boolean administrative(Actor actor, Row row, boolean lock) {
        if ("ADMINISTRATOR".equals(actor.role())) {
            return true;
        }
        return "HEAD_OF_DEPARTMENT".equals(actor.role())
                && member(actor.id(), row.department(), false);
    }

    /** Outgoing clinical actions: admin/head-of-department unrestricted in scope, doctor only personally assigned. */
    boolean mayActAsOutgoing(Actor actor, Row row) {
        if ("ADMINISTRATOR".equals(actor.role())) {
            return true;
        }
        if ("HEAD_OF_DEPARTMENT".equals(actor.role())) {
            return member(actor.id(), row.department(), false);
        }
        return "DOCTOR".equals(actor.role()) && actor.id() == row.outgoing()
                && member(actor.id(), row.department(), false);
    }

    /** Incoming clinical actions: admin/head-of-department unrestricted in scope, doctor only personally assigned. */
    boolean mayActAsIncoming(Actor actor, Row row) {
        if ("ADMINISTRATOR".equals(actor.role())) {
            return true;
        }
        if ("HEAD_OF_DEPARTMENT".equals(actor.role())) {
            return member(actor.id(), row.department(), false);
        }
        return "DOCTOR".equals(actor.role()) && actor.id() == row.incoming()
                && member(actor.id(), row.department(), false);
    }

    private void confirm(Actor actor, Row row, Command command, long assigned, String side,
            boolean administrative) {
        jdbc.update("INSERT INTO handover_confirmations (id, handover_id, revision, side, actor_id, actor_role, "
                        + "replaced_doctor_id, administrative, reason, confirmed_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), row.id(), row.revision(), side, actor.id(), actor.role(), assigned,
                administrative, command.reason(), Timestamp.from(clock.instant()));
    }

    void access(Actor actor, Row row) {
        if ("ADMINISTRATOR".equals(actor.role())) {
            return;
        }
        if (List.of("DOCTOR", "HEAD_OF_DEPARTMENT").contains(actor.role())
                && member(actor.id(), row.department(), false)) {
            return;
        }
        throw failure(404, "NOT_FOUND", "Передачу не знайдено.");
    }

    /** Huddle narration is visible to nurses; clinical handover writes remain doctor-only. */
    void huddleAccess(Actor actor, Row row) {
        if ("ADMINISTRATOR".equals(actor.role())) {
            return;
        }
        if (List.of("DOCTOR", "HEAD_OF_DEPARTMENT", "NURSE").contains(actor.role())
                && member(actor.id(), row.department(), false)) {
            return;
        }
        throw failure(404, "NOT_FOUND", "Передачу не знайдено.");
    }

    void huddleDepartmentAccess(Actor actor, UUID department) {
        if ("ADMINISTRATOR".equals(actor.role())) {
            return;
        }
        if (List.of("DOCTOR", "HEAD_OF_DEPARTMENT", "NURSE").contains(actor.role())
                && member(actor.id(), department, false)) {
            return;
        }
        throw failure(404, "NOT_FOUND", "Відділення недоступне.");
    }

    boolean member(long userId, UUID department, boolean manages) {
        return !jdbc.query("SELECT user_id FROM handover_department_members "
                + "WHERE user_id = ? AND department_id = ? AND active = TRUE"
                + (manages ? " AND manages_assignments = TRUE" : "") + " FOR UPDATE",
                (rs, index) -> rs.getLong(1), userId, department).isEmpty();
    }

    Row row(UUID id, boolean lock) {
        var rows = jdbc.query("SELECT id, department_id, incoming_date, outgoing_doctor_id, "
                        + "COALESCE(current_incoming_doctor_id, incoming_doctor_id), version, revision, status, "
                        + "incoming_doctor_id, assignment_epoch, no_show FROM handovers WHERE id = ?" + (lock ? " FOR UPDATE" : ""),
                (rs, index) -> new Row(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getDate(3).toLocalDate(), rs.getLong(4), rs.getLong(5), rs.getInt(6),
                        rs.getInt(7), rs.getString(8), rs.getLong(9), rs.getInt(10), rs.getBoolean(11)), id);
        if (rows.isEmpty()) {
            throw failure(404, "NOT_FOUND", "Передачу не знайдено.");
        }
        return rows.getFirst();
    }

    private void requireNoPendingSourceChanges(Row row) {
        Integer pending = jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_changes "
                + "WHERE handover_id = ? AND revision = ? AND status = 'PENDING'", Integer.class, row.id(), row.revision());
        if (pending != null && pending > 0) {
            throw failure(409, "HANDOVER_SOURCE_CHANGED",
                    "Є неопрацьовані зміни джерела. Застосуйте або явно відхиліть їх перед здачею/прийняттям.");
        }
    }

    private void completeness(Row row) {
        Boolean complete = jdbc.queryForObject("SELECT LENGTH(TRIM(summary)) > 0 AND (no_issues = TRUE OR EXISTS "
                + "(SELECT 1 FROM handover_patient_snapshots p WHERE p.handover_id = handover_revisions.handover_id "
                + "AND p.revision = handover_revisions.revision)) "
                + "FROM handover_revisions WHERE handover_id = ? AND revision = ?", Boolean.class, row.id(), row.revision());
        if (!Boolean.TRUE.equals(complete)) {
            throw failure(422, "BUSINESS_RULE", "Заповніть підсумок і явне підтвердження відсутності питань.");
        }
    }

    UUID event(Actor actor, UUID id, int revision, String action, String reason) {
        UUID eventId = UUID.randomUUID();
        jdbc.update("INSERT INTO handover_events (id, handover_id, revision, actor_id, actor_role, action, reason, occurred_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)", eventId, id, revision, actor.id(), actor.role(),
                action, reason, Timestamp.from(clock.instant()));
        jdbc.update("INSERT INTO handover_notifications (event_id) VALUES (?)", eventId);
        return eventId;
    }

    /** Local read/print evidence that must not create a delivery notification. */
    UUID auditOnly(Actor actor, UUID id, int revision, String action) {
        UUID eventId = UUID.randomUUID();
        jdbc.update("INSERT INTO handover_events (id, handover_id, revision, actor_id, actor_role, action, reason, occurred_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, NULL, ?)", eventId, id, revision, actor.id(), actor.role(),
                action, Timestamp.from(clock.instant()));
        return eventId;
    }

    private static void validate(Command command) {
        if (command == null || command.requestKey() == null || command.expectedVersion() < 0 || command.revision() < 1
                || command.action() == null
                || ("EDIT".equals(command.action()) && command.summary() == null)
                || (command.summary() != null && command.summary().length() > 20000)
                || (command.reason() != null && command.reason().length() > 500)) {
            throw failure(400, "VALIDATION_ERROR", "Некоректні параметри запиту.");
        }
    }

    private static void reason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw failure(422, "BUSINESS_RULE", "Вкажіть причину.");
        }
    }

    static boolean editable(Row row) {
        if (!List.of("DRAFT", "RETURNED", "READY_TO_SUBMIT").contains(row.status())) {
            throw failure(422, "DOCUMENT_LOCKED", "Редакція незмінна після здачі.");
        }
        return true;
    }

    void touchContent(UUID id) {
        jdbc.update("UPDATE handovers SET content_version = content_version + 1, source_attestation_id = NULL WHERE id = ?", id);
    }

    private int includeActiveListPpr(UUID id, int revision, UUID department) {
        HandoverPrescriptionDirectory directory = prescriptions.get();
        if (directory == null) {
            return 0;
        }
        var flags = jdbc.query("SELECT prescription_list_id FROM handover_list_ppr_flags "
                        + "WHERE department_id = ? AND active = TRUE ORDER BY prescription_list_id",
                (rs, index) -> rs.getObject(1, UUID.class), department);
        int included = 0;
        for (UUID listId : flags) {
            HandoverPrescriptionDirectory.ListSnapshot list;
            try {
                list = directory.load(listId).orElse(null);
            } catch (RuntimeException unavailable) {
                throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE",
                        "Джерело листків лікарських призначень недоступне; передачу не створено.");
            }
            if (list == null || "Finished".equals(list.status())) {
                continue;
            }
            Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM handover_patient_snapshots "
                            + "WHERE handover_id = ? AND revision = ? AND prescription_list_id = ?",
                    Integer.class, id, revision, listId);
            if (exists != null && exists > 0) {
                continue;
            }
            jdbc.update("INSERT INTO handover_patient_snapshots (id, handover_id, revision, episode_id, "
                            + "prescription_list_id, patient_id, department_id, hospitalization_id, episode_version, "
                            + "episode_status, ward, bed, inclusion_reason, content, prescription_snapshot, "
                            + "prescription_list_version) VALUES (?, ?, ?, NULL, ?, ?, ?, ?, 0, ?, NULL, NULL, 'PPR', '{}', ?, ?)",
                    UUID.randomUUID(), id, revision, list.id(), list.patientId(), department,
                    list.hospitalizationId(), list.status(), HandoverPrescriptionSnapshot.encode(list.items()),
                    list.version());
            included++;
        }
        return included;
    }

    Result contentCommand(Actor actor, UUID id, UUID key, int expectedVersion, int revision, String hash,
            String action, String reason, Function<Row, Boolean> mutation) {
        return contentCommand(actor, id, key, expectedVersion, revision, hash, action, reason, mutation, (row, event) -> {});
    }

    Result contentCommand(Actor actor, UUID id, UUID key, int expectedVersion, int revision, String hash,
            String action, String reason, Function<Row, Boolean> mutation, BiConsumer<Row, UUID> evidence) {
        if (key == null || expectedVersion < 0 || revision < 1) {
            throw failure(400, "VALIDATION_ERROR", "Потрібні ключ запиту, версія та редакція.");
        }
        return tx.execute(status -> {
            Row row = row(id, true);
            access(actor, row);
            var previous = jdbc.query("SELECT payload_hash, result_version, result_revision, result_status "
                            + "FROM handover_commands WHERE handover_id = ? AND actor_id = ? AND request_key = ?",
                    (rs, index) -> {
                        if (!hash.equals(rs.getString(1))) {
                            throw failure(409, "IDEMPOTENCY_CONFLICT", "Ключ запиту вже використано.");
                        }
                        return new Result(id, rs.getInt(2), rs.getInt(3), rs.getString(4));
                    }, id, actor.id(), key);
            if (!previous.isEmpty()) {
                return previous.getFirst();
            }
            if (row.version() != expectedVersion || row.revision() != revision) {
                throw failure(409, "HANDOVER_REVISION_CHANGED", "Редакція змінилася. Оновіть дані.");
            }
            boolean reset = mutation.apply(row);
            String next = reset && "READY_TO_SUBMIT".equals(row.status()) ? "DRAFT" : row.status();
            jdbc.update("UPDATE handovers SET version = version + 1, status = ? WHERE id = ?", next, id);
            UUID event = event(actor, id, revision, action, reason);
            evidence.accept(row, event);
            Result result = new Result(id, expectedVersion + 1, revision, next);
            jdbc.update("INSERT INTO handover_commands (handover_id, actor_id, request_key, payload_hash, "
                            + "result_version, result_revision, result_status) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    id, actor.id(), key, hash, result.version(), revision, next);
            return result;
        });
    }

    private static void state(Row row, String required) {
        if (!required.equals(row.status())) {
            throw failure(422, "BUSINESS_RULE", "Дія недоступна в поточному стані.");
        }
    }

    private static String hash(Command command) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(bytes)) {
                out.writeInt(command.expectedVersion());
                out.writeInt(command.revision());
                for (String value : new String[] {command.action(), command.summary(), command.reason()}) {
                    if (value == null) {
                        out.writeInt(-1);
                    } else {
                        byte[] encoded = value.getBytes(StandardCharsets.UTF_8);
                        out.writeInt(encoded.length);
                        out.write(encoded);
                    }
                }
                out.writeBoolean(command.noIssues());
                out.writeBoolean(command.checklist());
                out.writeBoolean(command.administrative());
            }
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(bytes.toByteArray()));
        } catch (NoSuchAlgorithmException | IOException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static HandoverFailure denied() {
        return failure(403, "FORBIDDEN", "Немає повноважень на цю дію.");
    }

    private static HandoverFailure failure(int status, String code, String message) {
        return new HandoverFailure(status, code, message);
    }
}
