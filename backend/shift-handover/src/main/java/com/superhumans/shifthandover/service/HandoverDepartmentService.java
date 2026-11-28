package com.superhumans.shifthandover.service;

import com.superhumans.handovercontract.HandoverDepartmentReader;
import java.time.LocalDate;
import java.util.ArrayList;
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
 * No department registry or name is invented; a clinician sees only own departments,
 * a technical administrator sees ids needed to grant access but no clinical detail.
 */
public final class HandoverDepartmentService {
    public record Option(UUID id, boolean member, boolean managesAssignments, Long activeEpisodes,
            LocalDate lastHandoverDate) {}

    private final JdbcTemplate jdbc;
    private final Supplier<HandoverDepartmentReader> departments;

    public HandoverDepartmentService(JdbcTemplate jdbc, Supplier<HandoverDepartmentReader> departments) {
        this.jdbc = jdbc;
        this.departments = departments;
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
            options.add(new Option(id, member, Boolean.TRUE.equals(membership.get(id)),
                    activeEpisodes.get(id), lastHandover.get(id)));
        }
        options.sort((left, right) -> left.id().toString().compareTo(right.id().toString()));
        return List.copyOf(options);
    }
}