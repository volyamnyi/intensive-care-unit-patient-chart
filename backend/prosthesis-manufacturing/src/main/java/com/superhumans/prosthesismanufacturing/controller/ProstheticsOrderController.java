package com.superhumans.prosthesismanufacturing.controller;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.mis.dto.DocumentMisDTO;
import com.superhumans.prosthesismanufacturing.dto.OrderDocumentResponse;
import com.superhumans.prosthesismanufacturing.service.ProstheticsOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/prosthesis-manufacturing/orders")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Validated
@Tag(name = "Prosthetics orders", description = "Read-only order registry (Doctor Eleks)")
public class ProstheticsOrderController {

    ProstheticsOrderService orderService;
    DomainAuditEmitter auditEmitter;

    @GetMapping
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "List orders")
    public List<com.superhumans.prosthesismanufacturing.dto.ProstheticsOrderResponse> list(
            @org.springframework.web.bind.annotation.RequestParam(required = false)
            @jakarta.validation.constraints.Pattern(regexp = "\\d+",
                    message = "ID пацієнта має містити лише цифри") String patientId,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String status) {
        return orderService.list(patientId, status);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "Get order by id")
    public com.superhumans.prosthesismanufacturing.dto.ProstheticsOrderResponse get(@PathVariable UUID id) {
        return orderService.get(id);
    }

    /**
     * Lists the limb-prosthesis order documents MIS holds for the patient
     * (setup step 2 — order selection). Backed by
     * limb-specific document procedures with {@code PatientID}, narrowed to
     * templates 120/121; documents whose {@code documentUrl} answers HTTP
     * 404 are excluded. The returned {@code documentUrl} values feed step 3
     * (review), which embeds them directly — no PDF is proxied or generated
     * by the application (MIS Data Policy: read-only).
     */
    @GetMapping("/documents")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "List MIS limb-prosthesis order documents for a patient")
    public List<DocumentMisDTO> documents(
            @org.springframework.web.bind.annotation.RequestParam
            @jakarta.validation.constraints.Pattern(regexp = "\\d+",
                    message = "ID пацієнта має містити лише цифри") String patientId) {
        return orderService.getAllLowerLimbsOrdersForByPatientId(patientId);
    }

    /**
     * Lists the lower-limb repair order documents MIS holds for the patient
     * ({@code spiDocumentLowerRepProsthesCheck}, template 346). Shown in the
     * same setup step 2 order block as the prosthesis documents; picking one
     * only switches the review to the repair document.
     */
    @GetMapping("/repair-documents")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "List MIS lower-limb repair order documents for a patient")
    public List<DocumentMisDTO> repairDocuments(
            @org.springframework.web.bind.annotation.RequestParam
            @jakarta.validation.constraints.Pattern(regexp = "\\d+",
                    message = "ID пацієнта має містити лише цифри") String patientId) {
        return orderService.getLowerLimbRepairDocumentsForPatient(patientId);
    }

    /**
     * Provisions (find-or-create) the local order for an MIS
     * limb-prosthesis document. Setup step 2 calls this when the
     * prosthetist picks an MIS document, so order selection never depends
     * on pre-existing local rows: an MIS order is always selectable and
     * executable.
     */
    @PostMapping("/provision")
    @PreAuthorize("@permissionService.has('PROSTHETICS_ORDER_MANAGE')")
    @Operation(summary = "Provision a local order from an MIS order document")
    public com.superhumans.prosthesismanufacturing.dto.ProstheticsOrderResponse provision(
            @jakarta.validation.Valid @RequestBody
            com.superhumans.prosthesismanufacturing.dto.OrderProvisionRequest request) {
        return orderService.provisionFromMis(request);
    }

    /**
     * Returns the MIS-hosted URL for the order document
     * (limb-specific document SPI → {@code documentUrl}). The client
     * opens this URL directly — no PDF is proxied or generated by the
     * application (MIS Data Policy: read-only).
     */
    @GetMapping("/{id}/document-url")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "Resolve MIS-hosted order document URL")
    @org.springframework.transaction.annotation.Transactional
    public OrderDocumentResponse getDocumentUrl(@PathVariable UUID id) {
        OrderDocumentResponse document = orderService.resolveDocumentUrl(id);
        auditDocumentView(id);
        return document;
    }

    @GetMapping("/{id}/lower-limb-repairs")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "List MIS lower-limb repair documents for the order's patient")
    @org.springframework.transaction.annotation.Transactional
    public List<ProstheticsOrderService.RepairDocument> lowerLimbRepairs(@PathVariable UUID id) {
        var documents = orderService.lowerLimbRepairs(id);
        if (!documents.isEmpty()) {
            auditDocumentView(id);
        }
        return documents;
    }

    private void auditDocumentView(UUID id) {
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.USER_ACTIVITY)
                .module("prosthetics")
                .functionalArea("order-document")
                .action("prosthetics.order.document.view")
                .actionType(ActionType.DOCUMENT_VIEW)
                .target(new AuditEvent.AuditTarget("ProstheticsOrder", id.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.API)
                .build());
    }
}
