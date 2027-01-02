package com.superhumans.medicationsheet.service;

import com.superhumans.medicationsheet.dto.AntibioticReport.Plan;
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
import java.util.UUID;
import java.util.HashMap;
import java.util.stream.Collectors;

/**
 * Resolves MIS catalog facts of a medicine ({@code medicineCategoryID} and
 * {@code medicinePackageName}) from the live MIS catalog
 * ({@code spiMedicineItemKindDetails}).
 *
 * <p>Both values are read from MIS only — the client never supplies them, so
 * neither the second-nurse rule nor the blood-component row highlight can be
 * spoofed through the API. The medicine name is matched exactly (trimmed,
 * case-insensitive) against the catalog entries; a value is accepted only when
 * every matching entry carries the same one.
 *
 * <p>Every unresolved case — MIS unavailable, name unknown to MIS, missing
 * value on the matched entry, or an ambiguous name with several values —
 * returns {@code null} ("unknown"). The execution rule then fails closed and
 * keeps the second-nurse confirmation mandatory; the package is NOT
 * fail-closed — an unknown package simply does not blink.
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
     * MIS catalog facts of one medicine, resolved with a single MIS round trip.
     *
     * @param medicineCategoryId   MIS category id, or {@code null} when unknown
     * @param medicinePackageName  MIS package name, or {@code null} when unknown
     */
    public record ResolvedMedicine(Long medicineCategoryId, String medicinePackageName, String medicineCategoryName) {
        public ResolvedMedicine(Long id, String packageName) {
            this(id, packageName, null);
        }

        /** Nothing could be resolved — both values stay unknown. */
        public static final ResolvedMedicine UNKNOWN = new ResolvedMedicine(null, null);
    }

    /**
     * Resolves the MIS category and package of a medicine with ONE catalog call.
     *
     * @param medicineName the medicine name as prescribed
     * @return the resolved values; never {@code null}, unresolved values are
     *     {@code null} inside the record
     */
    public ResolvedMedicine resolveMedicine(String medicineName) {
        if (medicineName == null || medicineName.isBlank()) {
            return ResolvedMedicine.UNKNOWN;
        }
        List<MedicineMisDTO> catalog;
        try {
            catalog = misService.searchMedicineCatalog(medicineName);
        } catch (MisApiException | IllegalStateException ex) {
            // MIS is unavailable or not configured - the medicine is still
            // prescribed, only its category and package stay unknown (2P stays
            // mandatory, the row does not blink).
            log.warn("MIS medicine catalog unavailable while resolving '{}': {}",
                    medicineName, ex.getMessage());
            return ResolvedMedicine.UNKNOWN;
        }
        if (catalog == null || catalog.isEmpty()) {
            log.info("MIS knows no catalog entry named '{}' - category and package stay unknown", medicineName);
            return ResolvedMedicine.UNKNOWN;
        }
        return match(medicineName, catalog);
    }

    // Resolve only the report snapshot. Never change stored categories or execution rules.
    public List<Plan> resolveReportCategories(List<Plan> plans, Set<UUID> imported) {
        var names = plans.stream().filter(p -> imported.contains(p.listId()) && p.missingCategory())
                .map(p -> normalizeName(p.medicine())).filter(name -> !name.isEmpty()).collect(Collectors.toSet());
        if (names.isEmpty()) return plans;
        List<MedicineMisDTO> catalog;
        try {
            catalog = misService.searchMedicineCatalog("");
        } catch (MisApiException | IllegalStateException ex) {
            log.warn("MIS medicine catalog unavailable for imported prescription report");
            return plans;
        }
        if (catalog == null || catalog.isEmpty()) return plans;
        var matches = catalog.stream().filter(m -> names.contains(normalizeName(m.getName())))
                .collect(Collectors.groupingBy(m -> normalizeName(m.getName())));
        var resolved = new HashMap<String, ResolvedMedicine>();
        matches.forEach((name, entries) -> resolved.put(name, match(name, entries)));
        return plans.stream().map(p -> {
            if (!imported.contains(p.listId()) || !p.missingCategory()) return p;
            var category = resolved.get(normalizeName(p.medicine()));
            if (category == null || category.medicineCategoryName() == null) return p;
            return p.withCategory(category.medicineCategoryId(), category.medicineCategoryName());
        }).toList();
    }

    private static ResolvedMedicine match(String medicineName, List<MedicineMisDTO> catalog) {
        String wanted = normalizeName(medicineName);
        Set<Long> categories = new LinkedHashSet<>();
        Set<String> categoryNames = new LinkedHashSet<>();
        boolean complete = true;
        Set<String> packages = new LinkedHashSet<>();
        for (MedicineMisDTO medicine : catalog) {
            if (!wanted.equals(normalizeName(medicine.getName()))) {
                continue;
            }
            Long categoryId = medicine.getMedicineCategoryId();
            String name = medicine.getMedicineCategoryName();
            if (categoryId == null || categoryId <= 0 || name == null || name.isBlank() || name.length() > 255) {
                complete = false;
            } else {
                categoryNames.add(name);
            }
            if (categoryId != null) {
                categories.add(categoryId);
            }
            String packageName = medicine.getMedicinePackageName();
            if (packageName != null && !packageName.isBlank()) {
                packages.add(packageName);
            }
        }
        return new ResolvedMedicine(singleValue(categories, "category", medicineName),
                singleValue(packages, "package", medicineName),
                complete && categories.size() == 1 && categoryNames.size() == 1
                        ? categoryNames.iterator().next() : null);
    }

    /**
     * @param medicineName the medicine name as prescribed
     * @return the MIS category id, or {@code null} when it cannot be resolved
     */
    public Long resolveCategoryId(String medicineName) {
        return resolveMedicine(medicineName).medicineCategoryId();
    }

    /**
     * Accepts a value only when every matching catalog entry carries the same
     * one; an ambiguous or empty set stays unknown instead of guessing.
     */
    private static <T> T singleValue(Set<T> values, String label, String medicineName) {
        if (values.size() == 1) {
            return values.iterator().next();
        }
        if (values.isEmpty()) {
            log.info("MIS {} unknown for medicine '{}' - {} stays unknown", label, medicineName, label);
        } else {
            log.warn("Ambiguous MIS {} for medicine '{}' ({} values) - {} stays unknown",
                    label, medicineName, values, label);
        }
        return null;
    }

    /** Trimmed, case-insensitive medicine name used for the exact MIS catalog match. */
    private static String normalizeName(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }
}
