package com.superhumans.prosthesismanufacturing.service;

import com.superhumans.exception.NotFoundException;
import com.superhumans.mis.MisService;
import com.superhumans.mis.dto.DocumentMisDTO;
import com.superhumans.mis.dto.PatientDTO;
import com.superhumans.prosthesismanufacturing.dto.OrderProvisionRequest;
import com.superhumans.prosthesismanufacturing.dto.ProstheticsOrderResponse;
import com.superhumans.prosthesismanufacturing.entity.OrderStatus;
import com.superhumans.prosthesismanufacturing.entity.ProductType;
import com.superhumans.prosthesismanufacturing.entity.ProstheticsOrder;
import com.superhumans.prosthesismanufacturing.entity.ProstheticsPatient;
import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.DataClass;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditChanges;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.prosthesismanufacturing.mapper.ProstheticsOrderMapper;
import com.superhumans.prosthesismanufacturing.repository.ProstheticsOrderRepository;
import com.superhumans.prosthesismanufacturing.repository.ProstheticsPatientRepository;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Prosthetics order registry. The order document itself is owned by MIS —
 * see {@code spiDocumentUpperProsthesCheck} /
 * {@code spiDocumentLowerProsthesCheck} response field {@code documentUrl}
 * surfaced via {@code GET /api/prosthesis-manufacturing/orders/{id}/document-url}
 * (added in #257). The legacy on-demand local PDF generator
 * ({@code ProstheticsPdfService.generateOrderRecipe}) and the
 * {@code recipe_pdf_data} column have been removed: ICU Chart is a read-only
 * client of MIS and must not synthesise order documents locally.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class ProstheticsOrderService {

    static final long LOWER_LIMB_REPAIR_TEMPLATE_ID = 346L;

    ProstheticsOrderRepository orderRepository;
    ProstheticsOrderMapper orderMapper;
    MisService misService;
    DocumentUrlAvailability documentUrlAvailability;
    ProstheticsPatientRepository patientRepository;
    DomainAuditEmitter auditEmitter;

    @Transactional(readOnly = true)
    public List<ProstheticsOrderResponse> list(String patientId, String status) {
        List<ProstheticsOrder> orders;
        if (patientId != null && status != null) {
            orders = orderRepository.findByPatientIdAndStatus(patientId, OrderStatus.valueOf(status));
        } else if (patientId != null) {
            orders = orderRepository.findByPatientId(patientId);
        } else if (status != null) {
            orders = orderRepository.findByStatus(OrderStatus.valueOf(status));
        } else {
            orders = orderRepository.findAll();
        }
        return orders.stream().map(orderMapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public ProstheticsOrderResponse get(UUID id) {
        return orderMapper.toResponse(load(id));
    }

    /**
     * Returns every limb-prosthesis order document MIS holds for the patient
     * ({@code spiDocumentUpperProsthesCheck} + {@code spiDocumentLowerProsthesCheck}
     * with {@code PatientID}). Powers setup step 2
     * (order selection): the returned {@code documentUrl} values feed step 3
     * (review), which embeds them directly.
     * <p>
     * A document is dropped when it has no URL or its URL answers HTTP 404
     * (verified per document via {@link DocumentUrlAvailability}); any other
     * probe outcome keeps the document (fail-open). MIS order is preserved.
     *
     * @param patientId digits-only MIS patient id
     * @throws NotFoundException when {@code patientId} is not numeric
     */
    @Transactional(readOnly = true)
    public List<DocumentMisDTO> getAllLowerLimbsOrdersForByPatientId(String patientId) {
        Long numericPatientId = parsePatientId(patientId);
        List<DocumentMisDTO> documents = misService.getPatientDocuments(numericPatientId);
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }
        return documents.stream()
                .filter(d -> d.getDocumentTemplateId() != null
                        && ProstheticsEligibilityService.ELIGIBLE_DOCUMENT_TEMPLATE_IDS
                                .contains(d.getDocumentTemplateId()))
                .filter(d -> d.getDocumentUrl() != null && !d.getDocumentUrl().isBlank())
                .filter(d -> documentUrlAvailability.isAvailable(d.getDocumentUrl()))
                .toList();
    }

    /**
     * Returns the lower-limb repair order documents MIS holds for the patient
     * ({@code spiDocumentLowerRepProsthesCheck}, template 346), with live
     * URLs only. Repair documents are selectable for viewing on setup step 2
     * but do not provision a manufacturing order.
     */
    @Transactional(readOnly = true)
    public List<DocumentMisDTO> getLowerLimbRepairDocumentsForPatient(String patientId) {
        Long numericPatientId = parsePatientId(patientId);
        List<DocumentMisDTO> documents = misService.getLowerLimbRepairDocuments(numericPatientId);
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }
        return documents.stream()
                .filter(d -> d.getPatientId() == null || numericPatientId.equals(d.getPatientId()))
                .filter(d -> Long.valueOf(LOWER_LIMB_REPAIR_TEMPLATE_ID).equals(d.getDocumentTemplateId()))
                .filter(d -> d.getDocumentUrl() != null && !d.getDocumentUrl().isBlank())
                .filter(d -> documentUrlAvailability.isAvailable(d.getDocumentUrl()))
                .toList();
    }

    /**
     * Provisions the local order for an MIS limb-prosthesis document
     * (setup step 2 → execution chain). Find-or-create by the deterministic
     * number {@code MIS-{patientId}-{documentId}}: picking the same MIS
     * document twice returns the same local order, never a duplicate.
     * The local patient row is created on demand from MIS demographics when
     * absent. Template 120 maps to {@code UPPER_LIMB}, 121 to
     * {@code LOWER_LIMB}.
     *
     * @throws NotFoundException when the patient id is not numeric, the
     *                           document is not a 120/121 order of this
     *                           patient, or its URL answers HTTP 404
     */
    @Transactional
    public ProstheticsOrderResponse provisionFromMis(OrderProvisionRequest request) {
        if (request == null || request.getDocumentId() == null) {
            throw new NotFoundException("ID документа є обов'язковим");
        }
        Long numericPatientId = parsePatientId(request.getPatientId());
        List<DocumentMisDTO> documents = misService.getPatientDocuments(numericPatientId);
        DocumentMisDTO match = documents == null ? null : documents.stream()
                .filter(d -> request.getDocumentId().equals(d.getDocumentId()))
                .filter(d -> d.getPatientId() == null || numericPatientId.equals(d.getPatientId()))
                .filter(d -> d.getDocumentTemplateId() != null
                        && ProstheticsEligibilityService.ELIGIBLE_DOCUMENT_TEMPLATE_IDS
                                .contains(d.getDocumentTemplateId()))
                .findFirst()
                .orElse(null);
        if (match == null) {
            throw new NotFoundException("Замовлення на протез не знайдено в MIS для пацієнта "
                    + request.getPatientId());
        }
        if (match.getDocumentUrl() == null || match.getDocumentUrl().isBlank()
                || !documentUrlAvailability.isAvailable(match.getDocumentUrl())) {
            throw new NotFoundException("Документ замовлення недоступний в MIS для пацієнта "
                    + request.getPatientId());
        }
        String orderNumber = "MIS-" + request.getPatientId() + "-" + request.getDocumentId();
        String misNumber = displayNumber(match);
        lockProvisionCreate(request.getPatientId(), orderNumber);
        UUID rootId = UUID.randomUUID();
        try (var ignored = auditEmitter.beginOperation(rootId)) {
            ProstheticsOrderResponse response = orderRepository.findByOrderNumber(orderNumber)
                    .map(existing -> {
                        if (misNumber != null) {
                            existing.setMisOrderNumber(misNumber);
                        }
                        return orderMapper.toResponse(existing);
                    })
                    .orElseGet(() -> orderMapper.toResponse(orderRepository.save(ProstheticsOrder.builder()
                            .orderNumber(orderNumber)
                            .misOrderNumber(misNumber)
                            .patient(ensureLocalPatient(request.getPatientId(), numericPatientId, match))
                            .productType(match.getDocumentTemplateId() == 120L
                                    ? ProductType.UPPER_LIMB : ProductType.LOWER_LIMB)
                            .productCode(match.getProductCode())
                            .prescriptionDate(match.getOrderDate() == null
                                    ? null : match.getOrderDate().toLocalDate())
                            .status(OrderStatus.NEW)
                            .build())));
            final UUID provisionedOrderId = response.getId();
            auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                    .auditId(rootId)
                    .actor(AuditActorResolver.fromCurrentContext())
                    .eventClass(EventClass.BUSINESS)
                    .module("prosthetics")
                    .functionalArea("order")
                    .action("prosthetics.order.provision")
                    .actionType(ActionType.ORDER_PROVISION)
                    .target(new AuditEvent.AuditTarget(
                            "ProstheticsOrder", provisionedOrderId.toString(), orderNumber))
                    .outcome(AuditEvent.AuditOutcome.SUCCESS)
                    .changes(List.of(AuditChanges.fieldChanged("orderProvision", DataClass.PII)))
                    .source(AuditEvent.AuditSource.API)
                    .build());
            return response;
        }
    }

    /**
     * #458: serializes the find-or-create section of {@link #provisionFromMis}
     * on the two confirmed unique keys — the patient id and the
     * {@code MIS-{patientId}-{documentId}} order number — acquired in a fixed
     * order so two concurrent provisions of the same document cannot deadlock.
     * Without the lock, both pass the check-then-act window together and the
     * loser of the unique-index race fails the whole transaction with the
     * generic 409 "Data integrity violation"; holding the locks until commit
     * lets the loser re-read the winner's row by order number and return the
     * same order id — no duplicates, no 409.
     */
    private void lockProvisionCreate(String patientId, String orderNumber) {
        orderRepository.lockAdvisory("prosthetics.provision.patient:" + patientId);
        orderRepository.lockAdvisory("prosthetics.provision.order:" + orderNumber);
    }

    private ProstheticsPatient ensureLocalPatient(
            String patientId, Long numericPatientId, DocumentMisDTO match) {
        return patientRepository.findById(patientId).orElseGet(() -> {
            PatientDTO mis = misService.getPatient(numericPatientId).orElse(null);
            String pib = mis != null && mis.getFullName() != null && !mis.getFullName().isBlank()
                    ? mis.getFullName()
                    : match.getPatientFullName();
            if (pib == null || pib.isBlank()) {
                pib = "Пацієнт " + patientId;
            }
            return patientRepository.save(ProstheticsPatient.builder()
                    .id(patientId)
                    .pib(pib)
                    .birthDate(mis != null && mis.getBirthDate() != null
                            ? mis.getBirthDate().toLocalDate() : null)
                    .gender(mis != null ? misSexToLabel(mis.getSexCode()) : null)
                    .phone(mis != null ? mis.getPhone() : null)
                    .email(mis != null ? mis.getEmail() : null)
                    .residence(mis != null ? mis.getAddress() : match.getPatientAddress())
                    .build());
        });
    }

    private static String misSexToLabel(String sexCode) {
        if (sexCode == null || sexCode.isBlank()) {
            return null;
        }
        return switch (sexCode.toUpperCase(java.util.Locale.ROOT)) {
            case "MAL" -> "Чоловіча";
            case "FEM" -> "Жіноча";
            default -> sexCode;
        };
    }

    private static Long parsePatientId(String patientId) {
        if (patientId == null || !patientId.chars().allMatch(Character::isDigit)) {
            throw new NotFoundException("Patient id is not numeric: " + patientId);
        }
        try {
            return Long.valueOf(patientId);
        } catch (NumberFormatException ex) {
            throw new NotFoundException("Patient id is not numeric: " + patientId);
        }
    }

    private static Long parsePatientIdAsLong(String patientId) {
        try {
            return Long.valueOf(patientId);
        } catch (NumberFormatException ex) {
            throw new NotFoundException("Patient id is not numeric: " + patientId);
        }
    }

    /**
     * Resolves the MIS-hosted URL for the order document
     * (limb-specific document SPI → {@code documentUrl}). The client opens
     * this URL directly — no PDF is proxied or generated by the application
     * (MIS Data Policy: read-only). Resolving the URL is a document view.
     */
    @Transactional
    public com.superhumans.prosthesismanufacturing.dto.OrderDocumentResponse resolveDocumentUrl(UUID id) {
        ProstheticsOrder order = orderRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Order not found: " + id));
        String patientId = order.getPatient() == null ? null : order.getPatient().getId();
        if (patientId == null) {
            throw new NotFoundException("Order has no patient: " + id);
        }
        Long numericPatientId = parsePatientIdAsLong(patientId);
        List<DocumentMisDTO> documents = misService.getPatientDocuments(numericPatientId);
        DocumentMisDTO match = findOrderDocument(order, documents);
        if (match == null) {
            throw new NotFoundException(
                    "Замовлення на протез не знайдено в MIS для пацієнта " + patientId);
        }
        // No audit emit here: the document view fires once per opening at the
        // controller boundary (ProstheticsOrderController.getDocumentUrl).
        return com.superhumans.prosthesismanufacturing.dto.OrderDocumentResponse.builder()
                .documentId(match.getDocumentId())
                .documentTemplateName(match.getDocumentTemplateName())
                .documentUrl(match.getDocumentUrl())
                .build();
    }

    public record RepairDocument(Long documentId, String orderNumber,
                                 java.time.LocalDateTime orderDate, String documentUrl) {}

    @Transactional
    public List<RepairDocument> lowerLimbRepairs(UUID id) {
        ProstheticsOrder order = orderRepository.findById(id)
                .filter(o -> o.getProductType() == ProductType.LOWER_LIMB && o.getPatient() != null)
                .orElseThrow(() -> new NotFoundException("Замовлення на протез нижніх кінцівок не знайдено"));
        Long patientId = parsePatientIdAsLong(order.getPatient().getId());
        return misService.getLowerLimbRepairDocuments(patientId).stream()
                .filter(d -> patientId.equals(d.getPatientId()) && Long.valueOf(346).equals(d.getDocumentTemplateId()))
                .filter(d -> d.getDocumentUrl() != null && d.getDocumentUrl().matches("(?i)https?://\\S+"))
                .map(d -> new RepairDocument(d.getDocumentId(), d.getOrderNumber(),
                        d.getOrderDate() != null ? d.getOrderDate() : d.getDocumentCreationDate(), d.getDocumentUrl()))
                .toList();
    }

    private static String displayNumber(DocumentMisDTO document) {
        String value = document.getOrderNumber();
        if (value == null || value.isBlank()) {
            return null;
        }
        value = value.strip();
        if (value.matches("[?][?]-[0-9]{2}-[0-9]+-[0-9]+")) {
            if (Long.valueOf(120).equals(document.getDocumentTemplateId())) {
                return "ПВ" + value.substring(2);
            }
            if (Long.valueOf(121).equals(document.getDocumentTemplateId())) {
                return "ПН" + value.substring(2);
            }
        }
        return value;
    }

    private ProstheticsOrder load(UUID id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Order not found: " + id));
    }

    /**
     * Picks the MIS document backing the order (#432): exact match on the
     * documentId parsed from the {@code MIS-{patientId}-{documentId}} order
     * number first; falls back to the first document with a URL (legacy
     * behavior) with a WARN so a wrong-document hand-off stays visible.
     * Returns null when no document carries a URL.
     */
    private DocumentMisDTO findOrderDocument(ProstheticsOrder order, List<DocumentMisDTO> documents) {
        if (documents != null) {
            Long documentId = ProductionReadService.parseMisDocumentId(order.getOrderNumber());
            if (documentId != null) {
                for (DocumentMisDTO document : documents) {
                    if (documentId.equals(document.getDocumentId())
                            && document.getDocumentUrl() != null
                            && !document.getDocumentUrl().isBlank()) {
                        return document;
                    }
                }
            }
            DocumentMisDTO fallback = documents.stream()
                    .filter(d -> d.getDocumentUrl() != null && !d.getDocumentUrl().isBlank())
                    .findFirst()
                    .orElse(null);
            if (fallback != null && documentId != null) {
                log.warn("Order {}: no MIS document with id {} — falling back to first document with URL ({})",
                        order.getId(), documentId, fallback.getDocumentId());
            }
            return fallback;
        }
        return null;
    }
}
