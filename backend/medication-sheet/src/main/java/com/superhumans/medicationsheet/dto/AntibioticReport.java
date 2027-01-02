package com.superhumans.medicationsheet.dto;

import com.superhumans.medicationsheet.entity.PrescriptionExecution;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A dated grid snapshot. The caller supplies the same latest live executions as the nurse grid. */
public record AntibioticReport(Long patientId, UUID hospitalizationId, UUID listId, int unclassified,
        List<Cell> cells) {

    public record Plan(UUID listId, String listStatus, UUID itemId, Boolean removed, String medicine,
            String method, String regime, Long categoryId, String categoryName, LocalDate day, UUID partId,
            String period, String dose, Boolean cancelled, Boolean completed, Boolean completedFinished) {

        public boolean missingCategory() {
            return categoryId == null && (categoryName == null || categoryName.isBlank());
        }

        public Plan withCategory(Long id, String name) {
            return new Plan(listId, listStatus, itemId, removed, medicine, method, regime, id, name,
                    day, partId, period, dose, cancelled, completed, completedFinished);
        }

        public boolean antibiotic() {
            return Long.valueOf(7).equals(categoryId) && "Антибіотики".equals(categoryName);
        }

        boolean unknown() {
            return categoryId == null || categoryId <= 0 || categoryName == null || categoryName.isBlank()
                    || (categoryId == 7) != "Антибіотики".equals(categoryName);
        }
    }

    public record Cell(UUID listId, boolean closed, UUID itemId, String medicine, String method,
            String regime, LocalDate day, UUID partId, String period, String dose, boolean cancelled,
            UUID executionId, LocalDate administeredDay, String actualDose) {}

    public static AntibioticReport from(Long patientId, UUID hospitalizationId, UUID listId,
            List<Plan> plans, Map<UUID, PrescriptionExecution> executions) {
        var unknown = new HashSet<UUID>();
        var cells = new ArrayList<Cell>();
        for (Plan p : plans) {
            if (p.unknown()) {
                unknown.add(p.itemId());
            }
            if (!p.antibiotic()) {
                continue;
            }
            var e = executions.get(p.partId());
            boolean cancelled = Boolean.TRUE.equals(p.cancelled());
            boolean confirmed = !cancelled && e != null && "Completed".equals(e.getStatus())
                    && !Boolean.TRUE.equals(e.getDeleted())
                    && (Boolean.TRUE.equals(p.completed()) || Boolean.TRUE.equals(p.completedFinished()));
            boolean removed = Boolean.TRUE.equals(p.removed());
            if (removed && !confirmed) {
                continue;
            }
            cells.add(new Cell(p.listId(), removed || "Finished".equals(p.listStatus()), p.itemId(),
                    p.medicine(), p.method(), p.regime(), p.day(), p.partId(), p.period(), p.dose(), cancelled,
                    confirmed ? e.getId() : null,
                    confirmed && e.getAdministeredAt() != null ? e.getAdministeredAt().toLocalDate() : null,
                    confirmed ? e.getActualDose() : null));
        }
        return new AntibioticReport(patientId, hospitalizationId, listId, unknown.size(), cells);
    }
}
