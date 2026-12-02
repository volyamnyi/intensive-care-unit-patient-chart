package com.superhumans.shifthandover.service;

import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.superhumans.entity.core.User;
import com.superhumans.entity.core.UserRole;
import com.superhumans.repository.core.UserRepository;
import com.superhumans.service.PermissionService;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Departments that actually have a MIS prescription-list scope. ICU is a local
 * subdepartment without its own MIS list scope and is not offered as a handover source.
 */
public final class HandoverDepartmentService {
    public static final String UNNAMED = "Відділення без назви";
    public record Option(UUID id, String name, String parentName, Long misDepartmentId, boolean member,
            boolean managesAssignments, Long activeEpisodes, LocalDate lastHandoverDate) {}
    public record NameInput(String name, String parentName, Long misDepartmentId) {}
    public record NameView(UUID departmentId, String name, String parentName, Long misDepartmentId, boolean created) {}

    private final JdbcTemplate jdbc;
    private final Supplier<HandoverPrescriptionDirectory> prescriptions;
    private final Clock clock;
    private final PermissionService permissions;
    private final UserRepository users;

    public HandoverDepartmentService(JdbcTemplate jdbc, Supplier<HandoverPrescriptionDirectory> prescriptions) {
        this(jdbc, prescriptions, Clock.systemUTC(), null, null);
    }

    public HandoverDepartmentService(JdbcTemplate jdbc, Supplier<HandoverPrescriptionDirectory> prescriptions,
            Clock clock) {
        this(jdbc, prescriptions, clock, null, null);
    }

    public HandoverDepartmentService(JdbcTemplate jdbc, Supplier<HandoverPrescriptionDirectory> prescriptions,
            Clock clock, PermissionService permissions) {
        this(jdbc, prescriptions, clock, permissions, null);
    }

    public HandoverDepartmentService(JdbcTemplate jdbc, Supplier<HandoverPrescriptionDirectory> prescriptions,
            Clock clock, PermissionService permissions, UserRepository users) {
        this.jdbc = jdbc;
        this.prescriptions = prescriptions;
        this.clock = clock;
        this.permissions = permissions;
        this.users = users;
    }

    /** Clinical selector: only departments the caller can actually work with. */
    public List<Option> list(HandoverService.Actor actor) {
        return options(actor, false);
    }

    /** Administration registry: every mapped department, also for a delegated manager. */
    public List<Option> registry(HandoverService.Actor actor) {
        requireManager(actor);
        return options(actor, true);
    }

    private List<Option> options(HandoverService.Actor actor, boolean allDepartments) {
        Map<UUID, Boolean> membership = new LinkedHashMap<>();
        jdbc.query("SELECT department_id, manages_assignments FROM handover_department_members "
                        + "WHERE user_id = ? AND active = TRUE ORDER BY department_id",
                rs -> {
                    membership.put(rs.getObject(1, UUID.class), rs.getBoolean(2));
                }, actor.id());
        Map<UUID, LocalDate> lastHandover = new LinkedHashMap<>();
        jdbc.query("SELECT department_id, MAX(incoming_date) FROM handovers GROUP BY department_id",
                rs -> {
                    lastHandover.put(rs.getObject(1, UUID.class), rs.getDate(2).toLocalDate());
                });
        java.util.Set<UUID> assignedDepartments = new java.util.HashSet<>();
        jdbc.query("SELECT DISTINCT department_id FROM handovers WHERE outgoing_doctor_id = ? "
                        + "OR COALESCE(current_incoming_doctor_id, incoming_doctor_id) = ?",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    assignedDepartments.add(rs.getObject(1, UUID.class));
                }, actor.id(), actor.id());
        var rows = jdbc.query("SELECT department_id, name, parent_name, mis_department_id FROM handover_departments "
                        + "WHERE mis_department_id IS NOT NULL ORDER BY department_id",
                (rs, index) -> new DepartmentRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getObject(4, Long.class)));
        HandoverPrescriptionDirectory directory = prescriptions.get();
        List<Option> options = new ArrayList<>();
        for (DepartmentRow row : rows) {
            boolean member = membership.containsKey(row.id());
            boolean globalScope = "ADMINISTRATOR".equals(actor.role()) || "HEAD_OF_DEPARTMENT".equals(actor.role());
            if (!allDepartments && !globalScope && !member && !assignedDepartments.contains(row.id())) {
                continue;
            }
            Long active = directory == null ? null : (long) directory.listActiveByDepartment(row.misDepartmentId()).size();
            options.add(new Option(row.id(), row.name(), row.parentName(), row.misDepartmentId(), member,
                    Boolean.TRUE.equals(membership.get(row.id())), active, lastHandover.get(row.id())));
        }
        options.sort(Comparator.comparing(HandoverDepartmentService::sortKey)
                .thenComparing(option -> option.id().toString()));
        return List.copyOf(options);
    }

    /**
     * Registers a label or the explicit MIS department mapping.
     *
     * <p>Registration is idempotent per MIS department: the unique index on {@code mis_department_id}
     * is authoritative, so a repeated submission with a fresh client UUID updates the existing row and
     * returns its real id instead of colliding with the constraint.
     */
    public NameView rename(HandoverService.Actor actor, UUID departmentId, NameInput input) {
        requireManager(actor);
        String name = input == null || input.name() == null ? "" : input.name().trim();
        String parent = input == null || input.parentName() == null ? null : input.parentName().trim();
        Long misId = input == null ? null : input.misDepartmentId();
        if (departmentId == null || name.isEmpty() || name.length() > 255 || parent != null && parent.length() > 255
                || misId != null && misId <= 0) {
            throw new HandoverFailure(400, "VALIDATION_ERROR",
                    "Потрібна непорожня назва відділення до 255 символів і коректний MIS-ідентифікатор.");
        }
        if (misId == null) {
            misId = misDepartmentId(departmentId);
        }
        Instant now = clock.instant();
        String parentValue = parent == null || parent.isEmpty() ? null : parent;
        DepartmentRow current = findById(departmentId);
        if (current != null && current.misDepartmentId() != null && misId != null
                && !misId.equals(current.misDepartmentId())) {
            throw new HandoverFailure(422, "BUSINESS_RULE",
                    "Цей запис уже прив'язаний до іншого відділення MIS. Оберіть відділення, яке ще не зареєстроване.");
        }
        DepartmentRow registered = misId == null ? null : findByMisId(misId);
        if (registered != null) {
            save(registered.id(), name, parentValue, misId, now, actor);
            autoAssignCounterpart(actor, registered.id());
            return new NameView(registered.id(), name, parentValue, misId, false);
        }
        boolean created = false;
        try {
            if (jdbc.update("UPDATE handover_departments SET name = ?, parent_name = ?, "
                            + "mis_department_id = ?, updated_at = ?, updated_by = ? WHERE department_id = ?",
                    name, parentValue, misId, Timestamp.from(now), actor.id(), departmentId) == 0) {
                jdbc.update("INSERT INTO handover_departments (department_id, name, parent_name, mis_department_id, "
                                + "updated_at, updated_by) VALUES (?, ?, ?, ?, ?, ?)",
                        departmentId, name, parentValue, misId, Timestamp.from(now), actor.id());
                created = true;
            }
            autoAssignCounterpart(actor, departmentId);
        } catch (DuplicateKeyException race) {
            DepartmentRow winner = misId == null ? null : findByMisId(misId);
            if (winner == null) {
                throw race;
            }
            save(winner.id(), name, parentValue, misId, now, actor);
            autoAssignCounterpart(actor, winner.id());
            return new NameView(winner.id(), name, parentValue, misId, false);
        }
        return new NameView(departmentId, name, parentValue, misId, created);
    }

    private void save(UUID departmentId, String name, String parentValue, Long misId, Instant now,
            HandoverService.Actor actor) {
        jdbc.update("UPDATE handover_departments SET name = ?, parent_name = ?, "
                        + "mis_department_id = ?, updated_at = ?, updated_by = ? WHERE department_id = ?",
                name, parentValue, misId, Timestamp.from(now), actor.id(), departmentId);
    }

    private void requireManager(HandoverService.Actor actor) {
        if ("ADMINISTRATOR".equals(actor.role()) || "HEAD_OF_DEPARTMENT".equals(actor.role())) {
            return;
        }
        throw new HandoverFailure(403, "FORBIDDEN", "Керування відділенням доступне адміністратору або завідувачу.");
    }

    /** Auto-assignment never duplicates or re-activates an existing membership. */
    private void autoAssignCounterpart(HandoverService.Actor actor, UUID departmentId) {
        if (users == null) {
            return;
        }
        UserRole counterpart = "ADMINISTRATOR".equals(actor.role())
                ? UserRole.HEAD_OF_DEPARTMENT
                : "HEAD_OF_DEPARTMENT".equals(actor.role()) ? UserRole.ADMINISTRATOR : null;
        if (counterpart == null) {
            return;
        }
        for (User user : users.findByRole(counterpart)) {
            if (Boolean.TRUE.equals(user.getDeleted())) {
                continue;
            }
            ensureMember(departmentId, user.getId(), true);
        }
        // The registering administrator or head of department themselves also gets access.
        if ("ADMINISTRATOR".equals(actor.role()) || "HEAD_OF_DEPARTMENT".equals(actor.role())) {
            ensureMember(departmentId, actor.id(), "HEAD_OF_DEPARTMENT".equals(actor.role()));
        }
    }

    private void ensureMember(UUID departmentId, long userId, boolean managesAssignments) {
        Integer existing = jdbc.queryForObject("SELECT COUNT(*) FROM handover_department_members "
                + "WHERE department_id = ? AND user_id = ?", Integer.class, departmentId, userId);
        if (existing != null && existing > 0) {
            return;
        }
        try {
            jdbc.update("INSERT INTO handover_department_members "
                            + "(department_id, user_id, active, manages_assignments, version) "
                            + "VALUES (?, ?, TRUE, ?, 0)", departmentId, userId, managesAssignments);
        } catch (DuplicateKeyException race) {
            // A concurrent registration already inserted the same membership.
        }
    }

    public Long misDepartmentId(UUID departmentId) {
        DepartmentRow row = findById(departmentId);
        return row == null ? null : row.misDepartmentId();
    }

    private DepartmentRow findById(UUID departmentId) {
        return jdbc.query("SELECT department_id, name, parent_name, mis_department_id FROM handover_departments "
                        + "WHERE department_id = ?",
                (rs, index) -> new DepartmentRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getObject(4, Long.class)), departmentId).stream().findFirst().orElse(null);
    }

    private DepartmentRow findByMisId(Long misId) {
        return jdbc.query("SELECT department_id, name, parent_name, mis_department_id FROM handover_departments "
                        + "WHERE mis_department_id = ?",
                (rs, index) -> new DepartmentRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getObject(4, Long.class)), misId).stream().findFirst().orElse(null);
    }

    private static String sortKey(Option option) {
        return (option.parentName() == null ? "" : option.parentName() + " ")
                + (option.name() == null ? "" : option.name());
    }

    private record DepartmentRow(UUID id, String name, String parentName, Long misDepartmentId) {}
}
