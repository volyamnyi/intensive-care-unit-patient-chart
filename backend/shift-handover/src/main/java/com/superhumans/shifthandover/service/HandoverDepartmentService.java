package com.superhumans.shifthandover.service;

import com.superhumans.handovercontract.HandoverDepartmentReader;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Departments that actually exist in clinical episodes or in the handover ledger.
 * Labels come from an explicit admin-managed registry; an unlabeled department is shown
 * as "Відділення без назви", never as a raw UUID.
 */
public final class HandoverDepartmentService {
    public static final String UNNAMED = "Відділення без назви";
    public record Option(UUID id, String name, String parentName, boolean member, boolean managesAssignments,
            Long activeEpisodes, LocalDate lastHandoverDate) {}
    public record NameInput(String name, String parentName) {}
    public record NameView(UUID id, String name, String parentName) {}

    private final JdbcTemplate jdbc;
    private final Supplier<HandoverDepartmentReader> departments;
    private final Clock clock;

    public HandoverDepartmentService(JdbcTemplate jdbc, Supplier<HandoverDepartmentReader> departments) {
        this(jdbc, departments, Clock.systemUTC());
    }

    public HandoverDepartmentService(JdbcTemplate jdbc, Supplier<HandoverDepartmentReader> departments, Clock clock) {
        this.jdbc = jdbc;
        this.departments = departments;
        this.clock = clock;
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
        Map<UUID, Long> activeEpisodes = new LinkedHashMap<>();
        HandoverDepartmentReader reader = departments.get();
        if (reader != null) {
            for (HandoverDepartmentReader.Department department : reader.list()) {
                activeEpisodes.put(department.id(), department.activeEpisodes());
            }
        }
        Map<UUID, NameView> names = names();
        Set<UUID> ids = new LinkedHashSet<>();
        ids.addAll(activeEpisodes.keySet());
        ids.addAll(membership.keySet());
        ids.addAll(lastHandover.keySet());
        List<Option> options = new ArrayList<>();
        for (UUID id : ids) {
            boolean member = membership.containsKey(id);
            if (!"ADMINISTRATOR".equals(actor.role()) && !member) {
                continue;
            }
            NameView name = names.get(id);
            options.add(new Option(id, name == null ? UNNAMED : name.name(),
                    name == null ? null : name.parentName(), member,
                    Boolean.TRUE.equals(membership.get(id)), activeEpisodes.get(id), lastHandover.get(id)));
        }
        options.sort(Comparator.comparing(HandoverDepartmentService::sortKey)
                .thenComparing(option -> option.id().toString()));
        return List.copyOf(options);
    }

    /** Only an administrator registers a label; clinical access remains department-scoped. */
    public NameView rename(HandoverService.Actor actor, UUID departmentId, NameInput input) {
        if (!"ADMINISTRATOR".equals(actor.role())) {
            throw new HandoverFailure(403, "FORBIDDEN", "Назву відділення змінює адміністратор.");
        }
        String name = input == null || input.name() == null ? "" : input.name().trim();
        String parent = input == null || input.parentName() == null ? null : input.parentName().trim();
        if (departmentId == null || name.isEmpty() || name.length() > 255 || parent != null && parent.length() > 255) {
            throw new HandoverFailure(400, "VALIDATION_ERROR",
                    "Потрібна непорожня назва відділення до 255 символів.");
        }
        Instant now = clock.instant();
        String parentValue = parent == null || parent.isEmpty() ? null : parent;
        int updated = jdbc.update("UPDATE handover_departments SET name = ?, parent_name = ?, "
                        + "updated_at = ?, updated_by = ? WHERE department_id = ?",
                name, parentValue, Timestamp.from(now), actor.id(), departmentId);
        if (updated == 0) {
            jdbc.update("INSERT INTO handover_departments (department_id, name, parent_name, updated_at, updated_by) "
                            + "VALUES (?, ?, ?, ?, ?)",
                    departmentId, name, parentValue, Timestamp.from(now), actor.id());
        }
        return new NameView(departmentId, name, parentValue);
    }

    private Map<UUID, NameView> names() {
        Map<UUID, NameView> names = new LinkedHashMap<>();
        jdbc.query("SELECT department_id, name, parent_name FROM handover_departments",
                rs -> {
                    UUID id = rs.getObject(1, UUID.class);
                    names.put(id, new NameView(id, rs.getString(2), rs.getString(3)));
                });
        return names;
    }

    private static String sortKey(Option option) {
        return (option.parentName() == null ? "" : option.parentName() + " ")
                + (option.name() == null ? "" : option.name());
    }
}