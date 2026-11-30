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
import com.superhumans.entity.core.PermissionCodes;
import com.superhumans.entity.core.User;
import com.superhumans.entity.core.UserRole;
import com.superhumans.repository.core.UserRepository;
import com.superhumans.service.PermissionService;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Departments that actually have a MIS prescription-list scope. ICU is a local
 * subdepartment without its own MIS list scope and is not offered as a handover source.
 */
public final class HandoverDepartmentService {
    public static final String UNNAMED = "Відділення без назви";
    public record Option(UUID id, String name, String parentName, boolean member, boolean managesAssignments,
            Long activeEpisodes, LocalDate lastHandoverDate) {}
    public record NameInput(String name, String parentName, Long misDepartmentId) {}
    public record NameView(UUID id, String name, String parentName, Long misDepartmentId) {}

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

    public List<Option> list(HandoverService.Actor actor) {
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
        var rows = jdbc.query("SELECT department_id, name, parent_name, mis_department_id FROM handover_departments "
                        + "WHERE mis_department_id IS NOT NULL ORDER BY department_id",
                (rs, index) -> new DepartmentRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getObject(4, Long.class)));
        HandoverPrescriptionDirectory directory = prescriptions.get();
        List<Option> options = new ArrayList<>();
        for (DepartmentRow row : rows) {
            boolean member = membership.containsKey(row.id());
            if (!"ADMINISTRATOR".equals(actor.role()) && !member) {
                continue;
            }
            Long active = directory == null ? null : (long) directory.listActiveByDepartment(row.misDepartmentId()).size();
            options.add(new Option(row.id(), row.name(), row.parentName(), member,
                    Boolean.TRUE.equals(membership.get(row.id())), active, lastHandover.get(row.id())));
        }
        options.sort(Comparator.comparing(HandoverDepartmentService::sortKey)
                .thenComparing(option -> option.id().toString()));
        return List.copyOf(options);
    }

    /** Only an administrator registers a label or the explicit MIS department mapping. */
    public NameView rename(HandoverService.Actor actor, UUID departmentId, NameInput input) {
        if (!"ADMINISTRATOR".equals(actor.role())
                && (permissions == null
                        || !permissions.hasForRole(UserRole.valueOf(actor.role()),
                                PermissionCodes.HANDOVER_DEPARTMENT_MANAGE))) {
            throw new HandoverFailure(403, "FORBIDDEN", "Назву відділення змінює адміністратор.");
        }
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
        int updated = jdbc.update("UPDATE handover_departments SET name = ?, parent_name = ?, "
                        + "mis_department_id = ?, updated_at = ?, updated_by = ? WHERE department_id = ?",
                name, parentValue, misId, Timestamp.from(now), actor.id(), departmentId);
        if (updated == 0) {
            jdbc.update("INSERT INTO handover_departments (department_id, name, parent_name, mis_department_id, "
                            + "updated_at, updated_by) VALUES (?, ?, ?, ?, ?, ?)",
                    departmentId, name, parentValue, misId, Timestamp.from(now), actor.id());
            autoAssignCounterpart(actor, departmentId);
        }
        return new NameView(departmentId, name, parentValue, misId);
    }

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
            jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active, manages_assignments, version) "
                    + "VALUES (?, ?, TRUE, TRUE, 0)", departmentId, user.getId());
        }
        // The registering user themselves, if a clinician, also gets access.
        if (!"ADMINISTRATOR".equals(actor.role()) && !"HEAD_OF_DEPARTMENT".equals(actor.role())) {
            return;
        }
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active, manages_assignments, version) "
                + "VALUES (?, ?, TRUE, ?, 0)",
                departmentId, actor.id(),
                "HEAD_OF_DEPARTMENT".equals(actor.role()));
    }

    public Long misDepartmentId(UUID departmentId) {
        return jdbc.query("SELECT mis_department_id FROM handover_departments WHERE department_id = ?",
                (rs, index) -> rs.getObject(1, Long.class), departmentId).stream().findFirst().orElse(null);
    }

    private static String sortKey(Option option) {
        return (option.parentName() == null ? "" : option.parentName() + " ")
                + (option.name() == null ? "" : option.name());
    }

    private record DepartmentRow(UUID id, String name, String parentName, Long misDepartmentId) {}
}