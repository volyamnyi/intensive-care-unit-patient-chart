package com.superhumans.medicationsheet.dto;

import com.superhumans.medicationsheet.entity.PrescriptionExecution;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class AntibioticReportTest {
    private final UUID id = UUID.randomUUID();

    private AntibioticReport.Plan plan(Long category, String name, boolean cancelled) {
        return new AntibioticReport.Plan(id, "Saved", UUID.randomUUID(), false, "Test", null, null,
                category, name, LocalDate.of(2026, 12, 1), id, "night", "1 g", cancelled, true, false);
    }

    @Test
    void excludesLegacyMissingConflictingAndOtherCategories() {
        var result = AntibioticReport.from(1L, null, id, List.of(plan(7L, null, false),
                plan(null, null, false), plan(3L, "Антибіотики", false),
                plan(3L, "Лікарські засоби", false), plan(7L, "Інша", false)), Map.of());
        assertThat(result.cells()).isEmpty();
        assertThat(result.unclassified()).isEqualTo(4);
    }

    @Test
    void onlyCompletedLiveExecutionQualifies() {
        var e = PrescriptionExecution.builder().status("Completed").build();
        e.setId(UUID.randomUUID());
        var plans = List.of(plan(7L, "Антибіотики", false), plan(7L, "Антибіотики", true));
        var result = AntibioticReport.from(1L, null, id, plans, Map.of(id, e));
        assertThat(result.cells().getFirst().executionId()).isEqualTo(e.getId());
        assertThat(result.cells().getLast().executionId()).isNull();
        e.setStatus("Cancelled");
        assertThat(AntibioticReport.from(1L, null, id, plans, Map.of(id, e)).cells())
                .allMatch(cell -> cell.executionId() == null);
        e.setStatus("Completed");
        e.setDeleted(true);
        assertThat(AntibioticReport.from(1L, null, id, plans, Map.of(id, e)).cells())
                .allMatch(cell -> cell.executionId() == null);
    }
}
