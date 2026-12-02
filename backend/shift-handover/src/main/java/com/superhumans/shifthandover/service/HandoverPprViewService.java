package com.superhumans.shifthandover.service;

import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Read model of PPR for the patients of one handover revision.
 *
 * <p>An unfrozen revision shows the live patient registry; a frozen revision is projected
 * from immutable events up to {@code frozen_at}, so later edits never rewrite what the
 * receiver saw. Names are best-effort from the prescription directory; an unavailable
 * directory keeps ids only and invents nothing.
 */
public final class HandoverPprViewService {
    public record Patient(long patientId, String patientName, boolean active, String comment, long version,
            Instant changedAt, long changedBy, String changedByRole) {}

    public record View(UUID handoverId, int revision, UUID departmentId, boolean frozen, Instant frozenAt,
            List<Patient> patients) {}

    private final HandoverService core;
    private final HandoverPatientPprService ppr;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Supplier<HandoverPrescriptionDirectory> prescriptions;

    public HandoverPprViewService(HandoverService core, HandoverPatientPprService ppr, JdbcTemplate jdbc,
            TransactionTemplate tx, Supplier<HandoverPrescriptionDirectory> prescriptions) {
        this.core = core;
        this.ppr = ppr;
        this.jdbc = jdbc;
        this.tx = tx;
        this.prescriptions = prescriptions;
    }

    public View view(HandoverService.Actor actor, UUID handoverId, Integer revision) {
        if (handoverId == null) {
            throw new HandoverFailure(400, "VALIDATION_ERROR", "Потрібна передача зміни.");
        }
        return tx.execute(status -> {
            HandoverService.Row row = core.row(handoverId, false);
            core.access(actor, row);
            int target = revision == null ? row.revision() : revision;
            if (target < 1) {
                throw new HandoverFailure(400, "VALIDATION_ERROR", "Некоректна редакція передачі.");
            }
            var frozen = jdbc.query("SELECT frozen_at FROM handover_revisions "
                            + "WHERE handover_id = ? AND revision = ?",
                    (rs, index) -> rs.getTimestamp(1) == null ? null : rs.getTimestamp(1).toInstant(),
                    handoverId, target);
            if (frozen.isEmpty()) {
                throw new HandoverFailure(404, "NOT_FOUND", "Редакцію передачі не знайдено.");
            }
            Instant frozenAt = frozen.getFirst();
            List<Long> patientIds = jdbc.query("SELECT DISTINCT patient_id FROM handover_patient_snapshots "
                            + "WHERE handover_id = ? AND revision = ? ORDER BY patient_id",
                    (rs, index) -> rs.getLong(1), handoverId, target);
            List<HandoverPatientPprService.State> states = frozenAt == null
                    ? ppr.states(actor, row.department(), patientIds)
                    : ppr.asOf(actor, row.department(), patientIds, frozenAt);
            Map<Long, String> names = patientNames(row.department(), patientIds);
            List<Patient> patients = states.stream()
                    .map(state -> new Patient(state.patientId(), names.get(state.patientId()), state.active(),
                            state.comment(), state.version(), state.lastChangedAt(), state.lastActorId(),
                            state.lastActorRole()))
                    .toList();
            return new View(handoverId, target, row.department(), frozenAt != null, frozenAt, patients);
        });
    }

    private Map<Long, String> patientNames(UUID departmentId, List<Long> patientIds) {
        Map<Long, String> names = new HashMap<>();
        HandoverPrescriptionDirectory directory = prescriptions.get();
        if (directory == null || patientIds.isEmpty()) {
            return names;
        }
        Long misDepartmentId = jdbc.query("SELECT mis_department_id FROM handover_departments "
                        + "WHERE department_id = ? AND mis_department_id IS NOT NULL",
                (rs, index) -> rs.getObject(1, Long.class), departmentId).stream().findFirst().orElse(null);
        if (misDepartmentId == null) {
            return names;
        }
        try {
            for (var list : directory.listActiveByDepartment(misDepartmentId)) {
                if (list.patientName() != null && patientIds.contains(list.patientId())) {
                    names.putIfAbsent(list.patientId(), list.patientName());
                }
            }
        } catch (RuntimeException unavailable) {
            // Names are cosmetic; ids remain authoritative and nothing is invented.
        }
        return names;
    }
}