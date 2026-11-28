package com.superhumans.shifthandover.service;

import com.superhumans.entity.core.User;
import com.superhumans.entity.core.UserRole;
import com.superhumans.handovercontract.HandoverEpisodeDirectory;
import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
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
    public record Episode(UUID episodeId, long patientId, String patientName, String ward, String bed, String status,
            int version) {}
    public record PrescriptionList(UUID listId, long patientId, String patientName, long departmentId,
            UUID hospitalizationId, String documentName, String status, int version, int itemCount) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final Supplier<HandoverEpisodeDirectory> episodes;
    private final Supplier<HandoverPrescriptionDirectory> prescriptions;

    public HandoverDirectoryService(HandoverService core, JdbcTemplate jdbc, UserRepository users,
            Supplier<HandoverEpisodeDirectory> episodes) {
        this(core, jdbc, users, episodes, () -> null);
    }

    public HandoverDirectoryService(HandoverService core, JdbcTemplate jdbc, UserRepository users,
            Supplier<HandoverEpisodeDirectory> episodes,
            Supplier<HandoverPrescriptionDirectory> prescriptions) {
        this.core = core;
        this.jdbc = jdbc;
        this.users = users;
        this.episodes = episodes;
        this.prescriptions = prescriptions;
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
                .map(value -> new Episode(value.id(), value.patientId(), value.patientName(), value.ward(), value.bed(),
                        value.status(), value.version()))
                .sorted(Comparator.comparingLong(Episode::patientId).thenComparing(Episode::episodeId))
                .toList();
    }

    /** Active medication lists in the MIS department mapped to this handover department. */
    public List<PrescriptionList> prescriptionLists(HandoverService.Actor actor, UUID departmentId) {
        requireAccess(actor, departmentId);
        Long misDepartmentId = misDepartmentId(departmentId);
        if (misDepartmentId == null) {
            throw new HandoverFailure(422, "BUSINESS_RULE",
                    "Відділення не пов’язане з відділенням MIS. Зверніться до адміністратора.");
        }
        HandoverPrescriptionDirectory directory = prescriptions.get();
        if (directory == null) {
            throw new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE", "Джерело листків призначень недоступне.");
        }
        return directory.listActiveByDepartment(misDepartmentId).stream()
                .map(value -> new PrescriptionList(value.id(), value.patientId(), value.patientName(),
                        value.departmentId(), value.hospitalizationId(), value.documentName(), value.status(),
                        value.version(), value.itemCount()))
                .sorted(Comparator.comparing(PrescriptionList::patientName,
                                Comparator.nullsLast(String::compareToIgnoreCase))
                        .thenComparingLong(PrescriptionList::patientId)
                        .thenComparing(PrescriptionList::listId))
                .toList();
    }

    public Long misDepartmentId(UUID departmentId) {
        return jdbc.query("SELECT mis_department_id FROM handover_departments WHERE department_id = ?",
                (rs, index) -> rs.getObject(1, Long.class), departmentId).stream().findFirst().orElse(null);
    }

    private void requireAccess(HandoverService.Actor actor, UUID departmentId) {
        if (departmentId == null || !core.departmentAccess(actor, departmentId)) {
            throw new HandoverFailure(404, "NOT_FOUND", "Відділення не знайдено.");
        }
    }

    private record Membership(long userId, boolean managesAssignments) {}
}