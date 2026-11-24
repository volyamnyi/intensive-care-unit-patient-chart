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
import static org.mockito.Mockito.when;

/**
 * #467: the MIS medicine category is the ONLY criterion of the second-nurse
 * confirmation, and it is read from MIS - never from the client.
 */
@ExtendWith(MockitoExtension.class)
class MedicineCategoryResolverTest {

    @Mock
    private MisService misService;

    private MedicineCategoryResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new MedicineCategoryResolver(misService);
    }

    private static MedicineMisDTO catalogItem(long id, String name, Long categoryId) {
        return MedicineMisDTO.builder()
                .id(id)
                .name(name)
                .medicineCategoryId(categoryId)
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
}
