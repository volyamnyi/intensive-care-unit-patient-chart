package com.superhumans.shifthandover.service;

import com.superhumans.entity.core.User;
import com.superhumans.entity.core.UserRole;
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
    public record PrescriptionList(UUID listId, long patientId, String patientName, long departmentId,
            UUID hospitalizationId, String documentName, String status, int version, int itemCount) {}

    private final HandoverService core;
    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final Supplier<HandoverPrescriptionDirectory> prescriptions;

    public HandoverDirectoryService(HandoverService core, JdbcTemplate jdbc, UserRepository users) {
        this(core, jdbc, users, () -> null);
    }

    public HandoverDirectoryService(HandoverService core, JdbcTemplate jdbc, UserRepository users,
            Supplier<HandoverPrescriptionDirectory> prescriptions) {
        this.core = core;
        this.jdbc = jdbc;
        this.users = users;
        this.prescriptions = prescriptions;
    }

    public List<Doctor> doctors(HandoverService.Actor actor, UUID departmentId) {
        requireAccess(actor, departmentId);
        Map<Long, Boolean> manages = new HashMap<>();
        jdbc.query("SELECT user_id, manages_assignments FROM handover_department_members "
                        + "WHERE department_id = ? AND active = TRUE ORDER BY user_id",
                (org.springframework.jdbc.core.RowCallbackHandler) rs ->
                        manages.put(rs.getLong(1), rs.getBoolean(2)), departmentId);
        List<User> candidates;
        if ("ADMINISTRATOR".equals(actor.role()) || "HEAD_OF_DEPARTMENT".equals(actor.role())) {
            // The removed doctor-assignment screen no longer maintains a separate roster;
            // the head of department picks the shift doctors from the active clinical staff.
            candidates = new ArrayList<>();
            candidates.addAll(users.findByRole(UserRole.DOCTOR));
            candidates.addAll(users.findByRole(UserRole.HEAD_OF_DEPARTMENT));
        } else {
            candidates = new ArrayList<>(users.findAllById(manages.keySet()).stream()
                    .filter(user -> manages.containsKey(user.getId())).toList());
        }
        List<Doctor> doctors = new ArrayList<>();
        for (User user : candidates) {
            if (user == null || Boolean.TRUE.equals(user.getDeleted())
                    || !Set.of(UserRole.DOCTOR, UserRole.HEAD_OF_DEPARTMENT).contains(user.getRole())) {
                continue;
            }
            doctors.add(new Doctor(user.getId(), user.getLogin(), user.getFullName(),
                    Boolean.TRUE.equals(manages.get(user.getId()))));
        }
        doctors.sort(Comparator.comparing(Doctor::fullName, Comparator.nullsLast(String::compareToIgnoreCase))
                .thenComparing(Doctor::login, Comparator.nullsLast(String::compareToIgnoreCase))
                .thenComparingLong(Doctor::userId));
        return List.copyOf(doctors);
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
        Integer mapped = jdbc.queryForObject("SELECT COUNT(*) FROM handover_departments "
                + "WHERE department_id = ? AND mis_department_id IS NOT NULL", Integer.class, departmentId);
        if (mapped == null || mapped == 0) {
            throw new HandoverFailure(404, "NOT_FOUND", "Відділення не знайдено.");
        }
    }
}