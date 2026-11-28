package com.superhumans.shifthandover.service;

import com.superhumans.entity.core.User;
import com.superhumans.entity.core.UserRole;
import com.superhumans.handovercontract.HandoverEpisodeDirectory;
import com.superhumans.repository.core.UserRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;

/** Read-only department directories for handover dropdowns; no ids are typed by the user. */
public final class HandoverDirectoryService {
    public record Doctor(long userId, String login, String fullName, boolean managesAssignments) {}
    public record Episode(UUID episodeId, long patientId, String ward, String bed, String status, int version) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final Supplier<HandoverEpisodeDirectory> episodes;

    public HandoverDirectoryService(HandoverService core, JdbcTemplate jdbc, UserRepository users,
            Supplier<HandoverEpisodeDirectory> episodes) {
        this.core = core;
        this.jdbc = jdbc;
        this.users = users;
        this.episodes = episodes;
    }

    public List<Doctor> doctors(HandoverService.Actor actor, UUID departmentId) {
        requireAccess(actor, departmentId);
        var memberships = jdbc.query("SELECT user_id, manages_assignments FROM handover_department_members "
                        + "WHERE department_id = ? AND active = TRUE ORDER BY user_id",
                (rs, index) -> new Membership(rs.getLong(1), rs.getBoolean(2)), departmentId);
        if (memberships.isEmpty()) {
            return List.of();
        }
        Map<Long, Boolean> manages = new HashMap<>();
        memberships.forEach(value -> manages.put(value.userId(), value.managesAssignments()));
        Map<Long, User> found = new HashMap<>();
        users.findAllById(manages.keySet()).forEach(user -> found.put(user.getId(), user));
        List<Doctor> doctors = new ArrayList<>();
        for (Membership membership : memberships) {
            User user = found.get(membership.userId());
            if (user == null || Boolean.TRUE.equals(user.getDeleted())
                    || !Set.of(UserRole.DOCTOR, UserRole.HEAD_OF_DEPARTMENT).contains(user.getRole())) {
                continue;
            }
            doctors.add(new Doctor(user.getId(), user.getLogin(), user.getFullName(), membership.managesAssignments()));
        }
        doctors.sort(Comparator.comparing(Doctor::fullName, Comparator.nullsLast(String::compareToIgnoreCase))
                .thenComparing(Doctor::login, Comparator.nullsLast(String::compareToIgnoreCase))
                .thenComparingLong(Doctor::userId));
        return List.copyOf(doctors);
    }

    public List<Episode> episodes(HandoverService.Actor actor, UUID departmentId) {
        requireAccess(actor, departmentId);
        HandoverEpisodeDirectory directory = episodes.get();
        if (directory == null) {
            throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE", "Джерело епізодів недоступне.");
        }
        return directory.listActiveByDepartment(departmentId).stream()
                .map(value -> new Episode(value.id(), value.patientId(), value.ward(), value.bed(),
                        value.status(), value.version()))
                .sorted(Comparator.comparingLong(Episode::patientId).thenComparing(Episode::episodeId))
                .toList();
    }

    private void requireAccess(HandoverService.Actor actor, UUID departmentId) {
        if (departmentId == null || !core.departmentAccess(actor, departmentId)) {
            throw new HandoverFailure(404, "NOT_FOUND", "Відділення не знайдено.");
        }
    }

    private record Membership(long userId, boolean managesAssignments) {}
}