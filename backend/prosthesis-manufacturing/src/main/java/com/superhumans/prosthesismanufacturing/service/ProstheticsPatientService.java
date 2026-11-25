package com.superhumans.prosthesismanufacturing.service;

import com.superhumans.exception.NotFoundException;
import com.superhumans.mis.MisService;
import com.superhumans.mis.dto.PatientDTO;
import com.superhumans.prosthesismanufacturing.dto.ProstheticsPatientResponse;
import com.superhumans.prosthesismanufacturing.entity.ProstheticsPatient;
import com.superhumans.prosthesismanufacturing.mapper.ProstheticsPatientMapper;
import com.superhumans.prosthesismanufacturing.repository.ProstheticsPatientRepository;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Patient registry facade.
 * <p>
 * <b>SINGLE SOURCE OF TRUTH POLICY:</b> all demographic patient data (ПІБ, date
 * of birth, sex, address, phone, email) comes from the MIS Integration Layer
 * (common module, 14-field {@code spiPatientProsthesCheck} contract) — never
 * from the local database. MIS no longer supplies height/weight, so
 * {@code heightCm}/{@code weightKg} fall back to the local
 * {@code prosthetics_patients} record when present. The local table otherwise
 * stores ONLY prosthesis-specific clinical data (amputation, stump, clinical
 * state) that the MIS API does not expose.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class ProstheticsPatientService {

    MisService misService;
    ProstheticsPatientRepository patientRepository;
    ProstheticsPatientMapper patientMapper;

    /**
     * Status-independent patient search (#471).
     * <p>
     * Lists every patient MIS reports, regardless of the MIS stay status. A
     * prosthesis is routinely manufactured after the patient was discharged,
     * transferred or closed, so the treatment-only roster used by the ICU
     * views must never hide those patients here. The status filter stays in
     * {@link MisService#getPatientsUnderTreatment()} and its ICU consumers;
     * this module deliberately reads {@link MisService#getAllPatients()} and
     * filters by the free-text query only.
     * <p>
     * Query matching mirrors the MIS roster filter removed from this path:
     * blank matches everything, otherwise contains-ignore-case over the
     * patient id, ПІБ and phone. MIS failures still degrade to the local
     * registry, and an empty match set keeps the pre-existing local fallback.
     *
     * @param query optional free-text filter (ПІБ / patient id / phone)
     * @return patients merged with the local prosthesis-specific fields
     */
    // readOnly: pure read, no audit emit (#391).
    public List<ProstheticsPatientResponse> search(String query) {
        List<PatientDTO> misPatients;
        try {
            misPatients = filterPatients(misService.getAllPatients(), query);
        } catch (Exception e) {
            log.warn("MIS patient roster failed, falling back to local registry: {}", e.getMessage());
            misPatients = List.of();
        }
        if (misPatients.isEmpty()) {
            return localSearchFallback(query);
        }
        List<ProstheticsPatientResponse> result = new ArrayList<>();
        for (PatientDTO mis : misPatients) {
            result.add(merge(mis, localPatient(mis.getId())));
        }
        // No audit emit here: read events fire once per opening at the
        // controller boundary (ProstheticsPatientController). Emitting here
        // would double-count HTTP openings and poison read-only callers
        // such as FlowInstanceService.toResponse (outbox INSERT inside a
        // read-only transaction aborts it in PostgreSQL).
        return result;
    }

    // readOnly: pure read, no audit emit (#391).
    public ProstheticsPatientResponse get(String id) {
        Long misId = parseId(id);
        if (misId != null) {
            try {
                Optional<PatientDTO> mis = misService.getPatient(misId);
                if (mis.isPresent()) {
                    return merge(mis.get(), localPatient(misId));
                }
            } catch (Exception e) {
                log.warn("MIS patient lookup failed for id={}, falling back to local registry: {}", id, e.getMessage());
            }
        }
        ProstheticsPatient local = patientRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Patient not found: " + id));
        return patientMapper.toResponse(local);
    }

    /**
     * Batched PIB lookup for list endpoints (#411 item 3).
     *
     * <p>One MIS roster fetch for the whole page instead of one
     * {@code getPatient} call per row. PIB is the MIS full name, so the batch
     * resolves exactly what the single-row {@link #get(String)} path resolves.
     * Failures degrade to an empty map so the caller falls back to the locally
     * stored PIB; ids MIS does not know are simply absent, never an exception.
     *
     * @param patientIds local prosthetics patient ids (digits-only strings)
     * @return patient id to PIB (MIS full name), never null
     */
    public java.util.Map<String, String> getPibs(java.util.Collection<String> patientIds) {
        java.util.Map<String, String> result = new java.util.LinkedHashMap<>();
        if (patientIds == null || patientIds.isEmpty()) {
            return result;
        }
        java.util.Set<String> wanted = new java.util.LinkedHashSet<>(patientIds);
        try {
            for (PatientDTO dto : misService.getAllPatients()) {
                if (dto == null || dto.getId() == null) {
                    continue;
                }
                String id = String.valueOf(dto.getId());
                if (wanted.contains(id) && StringUtils.hasText(dto.getFullName())) {
                    result.put(id, dto.getFullName());
                }
            }
        } catch (Exception e) {
            log.warn("Batched MIS roster lookup failed for {} ids, falling back to local PIB: {}",
                    wanted.size(), e.getMessage());
            return java.util.Map.of();
        }
        return result;
    }

    // ==================== helpers ====================

    /**
     * MIS is the single source of truth for demographics; the local record only
     * contributes prosthesis-specific clinical fields (cause, amputation, stump,
     * clinical state) that MIS does not provide.
     * <p>
     * Package-visible for reuse by {@code ProstheticsEligibilityService} (same
     * package, #259) so candidacy assessment shares the exact merge semantics.
     */
    ProstheticsPatientResponse merge(PatientDTO mis, Optional<ProstheticsPatient> local) {
        ProstheticsPatientResponse.ProstheticsPatientResponseBuilder b = ProstheticsPatientResponse.builder()
                .id(mis.getId() == null ? null : String.valueOf(mis.getId()))
                .departmentId(mis.getDepartmentId())
                .pib(mis.getFullName())
                .birthDate(mis.getBirthDate() == null ? null : mis.getBirthDate().toLocalDate())
                .gender(misSexToLabel(mis.getSexCode()))
                .heightCm(null)
                .weightKg(null)
                .residence(mis.getAddress())
                .phone(mis.getPhone())
                .email(mis.getEmail())
                .socialStatus(null);
        local.ifPresent(l -> {
            b.heightCm(l.getHeightCm())
                    .weightKg(l.getWeightKg())
                    .cause(l.getCause())
                    .amputationDate(l.getAmputationDate())
                    .affectedLimb(l.getAffectedLimb())
                    .amputationLevel(l.getAmputationLevel())
                    .amputationSite(l.getAmputationSite())
                    .healthStatus(l.getHealthStatus())
                    .clinicalState(l.getClinicalState())
                    .stump(l.getStump())
                    .socialStatus(l.getSocialStatus());
        });
        return b.build();
    }

    private Optional<ProstheticsPatient> localPatient(Long misId) {
        if (misId == null) {
            return Optional.empty();
        }
        return patientRepository.findById(String.valueOf(misId));
    }

    /**
     * Free-text filter over the full MIS roster (#471). Same rule the shared
     * MIS layer applies to its treatment-only roster, so search results stay
     * stable for the user: blank query matches everything, otherwise
     * contains-ignore-case over patient id, ПІБ and phone.
     */
    private static List<PatientDTO> filterPatients(List<PatientDTO> patients, String query) {
        if (query == null || query.isBlank()) {
            return patients;
        }
        String lower = query.toLowerCase(java.util.Locale.ROOT);
        return patients.stream()
                .filter(p -> (p.getId() != null && String.valueOf(p.getId()).contains(lower))
                        || containsIgnoreCase(p.getFullName(), lower)
                        || containsIgnoreCase(p.getPhone(), lower))
                .toList();
    }

    private static boolean containsIgnoreCase(String value, String lowerQuery) {
        return value != null && value.toLowerCase(java.util.Locale.ROOT).contains(lowerQuery);
    }

    private List<ProstheticsPatientResponse> localSearchFallback(String query) {
        List<ProstheticsPatient> patients;
        if (StringUtils.hasText(query)) {
            patients = patientRepository.findByPibContainingIgnoreCase(query.trim());
        } else {
            patients = patientRepository.findAll();
        }
        return patients.stream().map(patientMapper::toResponse).toList();
    }

    private Long parseId(String id) {
        if (id == null || id.isBlank() || !id.chars().allMatch(Character::isDigit)) {
            return null;
        }
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String misSexToLabel(String sexCode) {
        if (sexCode == null || sexCode.isBlank()) {
            return null;
        }
        return switch (sexCode.toUpperCase(java.util.Locale.ROOT)) {
            case "MAL" -> "Чоловіча";
            case "FEM" -> "Жіноча";
            default -> sexCode;
        };
    }
}
