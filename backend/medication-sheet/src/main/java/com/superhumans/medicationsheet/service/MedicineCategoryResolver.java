package com.superhumans.medicationsheet.service;

import com.superhumans.mis.MisApiException;
import com.superhumans.mis.MisService;
import com.superhumans.mis.dto.MedicineMisDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Resolves the MIS medicine category ({@code medicineCategoryID}) of a medicine
 * from the live MIS catalog ({@code spiMedicineItemKindDetails}).
 *
 * <p>The category is read from MIS only — the client never supplies it, so the
 * second-nurse rule cannot be spoofed through the API. The medicine name is
 * matched exactly (trimmed, case-insensitive) against the catalog entries; the
 * category is accepted only when every matching entry carries the same one.
 *
 * <p>Every unresolved case — MIS unavailable, name unknown to MIS, no category
 * on the matched entry, or an ambiguous name with several categories — returns
 * {@code null} ("category unknown"). The execution rule then fails closed and
 * keeps the second-nurse confirmation mandatory.
 *
 * <p>The component is deliberately NOT transactional: the MIS round trip must
 * not run inside the prescription write transaction (#383 — an external call
 * inside a transaction pins a connection in every datasource pool).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MedicineCategoryResolver {

    private final MisService misService;

    /**
     * @param medicineName the medicine name as prescribed
     * @return the MIS category id, or {@code null} when it cannot be resolved
     */
    public Long resolveCategoryId(String medicineName) {
        if (medicineName == null || medicineName.isBlank()) {
            return null;
        }
        List<MedicineMisDTO> catalog;
        try {
            catalog = misService.searchMedicineCatalog(medicineName);
        } catch (MisApiException | IllegalStateException ex) {
            // MIS is unavailable or not configured - the medicine is still
            // prescribed, only its category stays unknown (and 2P stays
            // mandatory).
            log.warn("MIS medicine catalog unavailable while resolving the category of '{}': {}",
                    medicineName, ex.getMessage());
            return null;
        }
        if (catalog == null || catalog.isEmpty()) {
            log.info("MIS knows no catalog entry named '{}' - medicine category stays unknown", medicineName);
            return null;
        }
        String wanted = normalizeName(medicineName);
        Set<Long> categories = new LinkedHashSet<>();
        for (MedicineMisDTO medicine : catalog) {
            if (!wanted.equals(normalizeName(medicine.getName()))) {
                continue;
            }
            Long categoryId = medicine.getMedicineCategoryId();
            if (categoryId != null) {
                categories.add(categoryId);
            }
        }
        if (categories.size() == 1) {
            return categories.iterator().next();
        }
        if (categories.isEmpty()) {
            log.info("MIS category unknown for medicine '{}' - medicine category stays unknown", medicineName);
        } else {
            log.warn("Ambiguous MIS category for medicine '{}' ({} values) - medicine category stays unknown",
                    medicineName, categories);
        }
        return null;
    }

    /** Trimmed, case-insensitive medicine name used for the exact MIS catalog match. */
    private static String normalizeName(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }
}
