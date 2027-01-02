package com.superhumans.medicationsheet.service;

import com.superhumans.mis.MisApiException;
import com.superhumans.mis.MisService;
import com.superhumans.mis.dto.MedicineMisDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * #467/#474: the MIS medicine category and package are the ONLY source of the
 * second-nurse rule and the blood-component row highlight, and they are read
 * from MIS - never from the client.
 */
@ExtendWith(MockitoExtension.class)
class MedicineCategoryResolverTest {

    private static final String BLOOD_COMPONENTS = "Компоненти та препарати крові";

    @Mock
    private MisService misService;

    private MedicineCategoryResolver resolver;

    @Test
    void snapshotsOnlyAnUnambiguousCompleteCategoryPair() {
        var first = catalogItem(1, "Test", 7L);
        first.setMedicineCategoryName("Антибіотики");
        var partial = catalogItem(2, "Test", 7L);
        when(misService.searchMedicineCatalog("Test")).thenReturn(List.of(first))
                .thenReturn(List.of(first, partial));
        assertThat(resolver.resolveMedicine("Test").medicineCategoryName()).isEqualTo("Антибіотики");
        assertThat(resolver.resolveMedicine("Test").medicineCategoryName()).isNull();
        partial.setMedicineCategoryName("Інша");
        assertThat(resolver.resolveMedicine("Test").medicineCategoryName()).isNull();
    }

    @Test
    void resolvesOnlyImportedPlansFromOneSnapshotWithoutInventingExecutions() {
        var imported = java.util.UUID.randomUUID();
        var nativeId = java.util.UUID.randomUUID();
        var first = catalogItem(1, "Test", 7L);
        first.setMedicineCategoryName("Антибіотики");
        var conflict = catalogItem(2, "Test", 8L);
        conflict.setMedicineCategoryName("Інша");
        when(misService.searchMedicineCatalog("")).thenReturn(List.of(first))
                .thenReturn(List.of(first, conflict)).thenThrow(new IllegalStateException());
        var old = plan(imported, "Finished");
        var reopened = plan(imported, "Saved");
        var local = plan(nativeId, "Saved");
        var rows = List.of(old, reopened, local);
        var ids = java.util.Set.of(imported);
        var resolved = resolver.resolveReportCategories(rows, ids);
        verify(misService, times(1)).searchMedicineCatalog("");
        assertThat(resolved.get(2)).isSameAs(local);
        assertThat(old.categoryId()).isNull();
        var report = com.superhumans.medicationsheet.dto.AntibioticReport.from(
                1L, null, imported, resolved, java.util.Map.of());
        assertThat(report.cells()).hasSize(2).allMatch(c -> c.executionId() == null);
        assertThat(report.unclassified()).isEqualTo(1);
        assertThat(resolver.resolveReportCategories(rows, ids)).isEqualTo(rows);
        assertThat(resolver.resolveReportCategories(rows, ids)).isEqualTo(rows);
    }

    private com.superhumans.medicationsheet.dto.AntibioticReport.Plan plan(java.util.UUID id, String status) {
        return new com.superhumans.medicationsheet.dto.AntibioticReport.Plan(id, status, java.util.UUID.randomUUID(),
                false, " test ", null, null, null, null, java.time.LocalDate.of(2026,1,1),
                java.util.UUID.randomUUID(), "morning", "1", false, true, false);
    }

    @BeforeEach
    void setUp() {
        resolver = new MedicineCategoryResolver(misService);
    }

    private static MedicineMisDTO catalogItem(long id, String name, Long categoryId) {
        return catalogItem(id, name, categoryId, null);
    }

    private static MedicineMisDTO catalogItem(long id, String name, Long categoryId, String packageName) {
        return MedicineMisDTO.builder()
                .id(id)
                .name(name)
                .medicineCategoryId(categoryId)
                .medicinePackageName(packageName)
                .build();
    }

    @Test
    void resolveCategoryId_readsTheCategoryFromTheMisCatalog() {
        when(misService.searchMedicineCatalog("Amoxicillin"))
                .thenReturn(List.of(catalogItem(1L, "Amoxicillin", 7L)));

        assertThat(resolver.resolveCategoryId("Amoxicillin")).isEqualTo(7L);
    }

    @Test
    void resolveCategoryId_matchesTheNameIgnoringCaseAndSpaces() {
        when(misService.searchMedicineCatalog("  paracetamol 500 mg "))
                .thenReturn(List.of(catalogItem(1L, "Paracetamol 500 mg", 3L)));

        assertThat(resolver.resolveCategoryId("  paracetamol 500 mg ")).isEqualTo(3L);
    }

    @Test
    void resolveCategoryId_ignoresEntriesThatOnlyContainTheName() {
        // The MIS search is a "contains" filter - only an exact name match counts.
        when(misService.searchMedicineCatalog("Amox"))
                .thenReturn(List.of(
                        catalogItem(1L, "Amoxicillin 250 mg", 3L),
                        catalogItem(2L, "Amoxicillin 500 mg", 7L)));

        assertThat(resolver.resolveCategoryId("Amox")).isNull();
    }

    @Test
    void resolveCategoryId_returnsNull_whenTheNameIsUnknownToMis() {
        when(misService.searchMedicineCatalog("Unknown drug")).thenReturn(List.of());

        assertThat(resolver.resolveCategoryId("Unknown drug")).isNull();
    }

    @Test
    void resolveCategoryId_returnsNull_whenTheMatchedEntryHasNoCategory() {
        when(misService.searchMedicineCatalog("Aspirin"))
                .thenReturn(List.of(catalogItem(1L, "Aspirin", null)));

        assertThat(resolver.resolveCategoryId("Aspirin")).isNull();
    }

    @Test
    void resolveCategoryId_returnsNull_whenTheNameIsAmbiguous() {
        // The same name in two categories cannot be resolved - the server fails
        // closed instead of guessing (a guess could downgrade category 7).
        when(misService.searchMedicineCatalog("Amoxicillin"))
                .thenReturn(List.of(
                        catalogItem(1L, "Amoxicillin", 7L),
                        catalogItem(2L, "Amoxicillin", 3L)));

        assertThat(resolver.resolveCategoryId("Amoxicillin")).isNull();
    }

    @Test
    void resolveCategoryId_returnsNull_whenMisIsUnavailable() {
        when(misService.searchMedicineCatalog("Amoxicillin"))
                .thenThrow(new MisApiException("MIS API call failed: spiMedicineItemKindDetails"));

        assertThat(resolver.resolveCategoryId("Amoxicillin")).isNull();
    }

    @Test
    void resolveCategoryId_returnsNull_whenMisIsNotConfigured() {
        when(misService.searchMedicineCatalog("Amoxicillin"))
                .thenThrow(new IllegalStateException("MIS API misconfigured, missing: app.mis.api.base-url"));

        assertThat(resolver.resolveCategoryId("Amoxicillin")).isNull();
    }

    @Test
    void resolveCategoryId_returnsNull_forABlankName() {
        assertThat(resolver.resolveCategoryId(" ")).isNull();
        assertThat(resolver.resolveCategoryId(null)).isNull();
    }

    // ---------------------------- #474 package ----------------------------

    @Test
    void resolveMedicine_readsTheCategoryAndPackageWithOneCatalogCall() {
        when(misService.searchMedicineCatalog("Еритроцитарна маса"))
                .thenReturn(List.of(catalogItem(1L, "Еритроцитарна маса", 7L, BLOOD_COMPONENTS)));

        MedicineCategoryResolver.ResolvedMedicine resolved = resolver.resolveMedicine("Еритроцитарна маса");

        assertThat(resolved.medicineCategoryId()).isEqualTo(7L);
        assertThat(resolved.medicinePackageName()).isEqualTo(BLOOD_COMPONENTS);
        verify(misService, times(1)).searchMedicineCatalog("Еритроцитарна маса");
    }

    @Test
    void resolveMedicine_preservesTheExactPackageValue() {
        // Only the medicine name used for matching is trimmed/case-folded; the
        // stored package keeps the exact MIS string.
        String exact = " " + BLOOD_COMPONENTS + " ";
        when(misService.searchMedicineCatalog("  erythrocyte mass "))
                .thenReturn(List.of(catalogItem(1L, "Erythrocyte mass", 7L, exact)));

        assertThat(resolver.resolveMedicine("  erythrocyte mass ").medicinePackageName()).isEqualTo(exact);
    }

    @Test
    void resolveMedicine_returnsNullPackage_whenTheMatchedEntryHasNoPackage() {
        when(misService.searchMedicineCatalog("Aspirin"))
                .thenReturn(List.of(catalogItem(1L, "Aspirin", 3L, null)));

        MedicineCategoryResolver.ResolvedMedicine resolved = resolver.resolveMedicine("Aspirin");

        assertThat(resolved.medicineCategoryId()).isEqualTo(3L);
        assertThat(resolved.medicinePackageName()).isNull();
    }

    @Test
    void resolveMedicine_returnsNullPackage_whenThePackageIsBlank() {
        when(misService.searchMedicineCatalog("Aspirin"))
                .thenReturn(List.of(catalogItem(1L, "Aspirin", 3L, "   ")));

        assertThat(resolver.resolveMedicine("Aspirin").medicinePackageName()).isNull();
    }

    @Test
    void resolveMedicine_returnsNullPackage_whenThePackageIsAmbiguous() {
        // The category still resolves; only the conflicting package stays unknown.
        when(misService.searchMedicineCatalog("Amoxicillin"))
                .thenReturn(List.of(
                        catalogItem(1L, "Amoxicillin", 7L, BLOOD_COMPONENTS),
                        catalogItem(2L, "Amoxicillin", 7L, "Інша упаковка")));

        MedicineCategoryResolver.ResolvedMedicine resolved = resolver.resolveMedicine("Amoxicillin");

        assertThat(resolved.medicineCategoryId()).isEqualTo(7L);
        assertThat(resolved.medicinePackageName()).isNull();
    }

    @Test
    void resolveMedicine_returnsNullValues_whenMisIsUnavailable() {
        when(misService.searchMedicineCatalog("Amoxicillin"))
                .thenThrow(new MisApiException("MIS API call failed: spiMedicineItemKindDetails"));

        MedicineCategoryResolver.ResolvedMedicine resolved = resolver.resolveMedicine("Amoxicillin");

        assertThat(resolved.medicineCategoryId()).isNull();
        assertThat(resolved.medicinePackageName()).isNull();
    }

    @Test
    void resolveMedicine_returnsUnknown_forABlankName() {
        assertThat(resolver.resolveMedicine(" ").medicineCategoryId()).isNull();
        assertThat(resolver.resolveMedicine(" ").medicinePackageName()).isNull();
        assertThat(resolver.resolveMedicine(null).medicineCategoryId()).isNull();
        assertThat(resolver.resolveMedicine(null).medicinePackageName()).isNull();
    }
}
