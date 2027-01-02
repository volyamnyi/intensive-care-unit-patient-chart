package com.superhumans.medicationsheet.controller;

import com.superhumans.medicationsheet.entity.PrescriptionList;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;

import com.superhumans.medicationsheet.dto.*;
import com.superhumans.medicationsheet.mapper.*;
import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.medicationsheet.pdf.PrescriptionPdfService;
import com.superhumans.mis.MisService;
import com.superhumans.medicationsheet.entity.PrescriptionDayPart;
import com.superhumans.medicationsheet.entity.PrescriptionExecution;
import com.superhumans.medicationsheet.entity.PrescriptionItem;
import com.superhumans.medicationsheet.entity.PrescriptionItemDay;
import com.superhumans.medicationsheet.legacy.LegacyImport.ArchivePage;
import com.superhumans.medicationsheet.service.LegacyImportService;
import com.superhumans.medicationsheet.service.MedicineCategoryResolver;
import com.superhumans.medicationsheet.service.PrescriptionExecutionService;
import com.superhumans.medicationsheet.service.PrescriptionItemService;
import com.superhumans.medicationsheet.service.PrescriptionListService;
import com.superhumans.medicationsheet.service.VitalSignService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import com.superhumans.exception.BadRequestException;

@Slf4j
@RestController
@RequestMapping("/api/prescriptions")
@RequiredArgsConstructor
@Tag(name = "Prescriptions", description = "Prescription management - листок лікарських призначень (Form 003-4/о)")
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class PrescriptionController {

    PrescriptionListService listService;
    LegacyImportService legacyImports;
    PrescriptionItemService itemService;
    PrescriptionExecutionService executionService;
    VitalSignService vitalSignService;
    PrescriptionPdfService prescriptionPdfService;
    MisService misService;
    MedicineCategoryResolver medicineCategoryResolver;
    PrescriptionListMapper prescriptionListMapper;
    PrescriptionItemMapper prescriptionItemMapper;
    PrescriptionDayPartMapper prescriptionDayPartMapper;
    MedicineCatalogMapper medicineCatalogMapper;
    DomainAuditEmitter auditEmitter;

    public record RouteConfirmation(String medicineMethod) {}

    @PutMapping("/items/{itemId}/confirm-route")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT') and @permissionService.has('PRESCRIPTION_CREATE') and @permissionService.has('MODULE_MEDICATION_ACCESS')")
    public ResponseEntity<Void> confirmRoute(@PathVariable UUID itemId, @RequestBody RouteConfirmation request) {
        itemService.confirmRoute(itemId, request.medicineMethod(), com.superhumans.util.AuthUsers.currentIdOrSystem());
        return ResponseEntity.noContent().build();
    }

    public record ReopenImport(Long patientId, Integer version) {}

    @PostMapping("/archive/{id}/reopen")
    @PreAuthorize("hasAnyRole('DOCTOR','HEAD_OF_DEPARTMENT') and @permissionService.has('PRESCRIPTION_LIST_CREATE') and @permissionService.has('MODULE_MEDICATION_ACCESS') and @permissionService.has('PATIENT_VIEW')")
    public ResponseEntity<Void> reopenImport(@PathVariable UUID id, @RequestBody ReopenImport request) {
        listService.reopenImport(id, request.patientId(), request.version(), com.superhumans.util.AuthUsers.currentIdOrSystem());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/archive")
    @PreAuthorize("@permissionService.has('PATIENT_VIEW') and @permissionService.has('MODULE_MEDICATION_ACCESS')")
    public ArchivePage archive(@RequestParam(required = false) String patientId,
                               @RequestParam(defaultValue = "0") int page) {
        if (page < 0) throw new BadRequestException("Перевірте номер сторінки.");
        // Only an omitted filter may select the global archive. A blank ID is invalid.
        if (patientId == null) return legacyImports.archive(null, page);
        long id;
        try {
            id = Long.parseLong(patientId);
        } catch (NumberFormatException e) {
            throw new BadRequestException("Перевірте ID пацієнта.");
        }
        if (id <= 0) throw new BadRequestException("Перевірте ID пацієнта.");
        return legacyImports.archive(id, page);
    }

    @GetMapping
    @PreAuthorize("@permissionService.has('PATIENT_VIEW')")
    @Operation(summary = "Get prescriptions by patient ID", description = "Retrieves working prescription lists for a patient, including manually reopened imports")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Successfully retrieved prescription lists"),
            @ApiResponse(responseCode = "401", description = "Unauthorized")
    })
    public List<PrescriptionListResponse> getByPatient(
            @Parameter(description = "Patient ID from MIS") @RequestParam Long patientId) {
        return patientLists(patientId, false);
    }

    @GetMapping("/antibiotics/lists")
    @PreAuthorize("@permissionService.has('PATIENT_VIEW') and @permissionService.has('MODULE_MEDICATION_ACCESS')")
    public List<PrescriptionListResponse> antibioticLists(@RequestParam Long patientId) {
        return patientLists(patientId, true);
    }

    private List<PrescriptionListResponse> patientLists(Long patientId, boolean includeArchive) {
        var lists = listService.getByPatient(patientId);
        if (lists.isEmpty()) return List.of();
        var imported = legacyImports.importedIds(patientId);
        return lists.stream().filter(list -> includeArchive || !imported.contains(list.getId()) || "Saved".equals(list.getStatus()))
                .map(list -> {
                    var response = prescriptionListMapper.toResponse(list);
                    response.setImported(imported.contains(list.getId()));
                    return response;
                }).toList();
    }

    @GetMapping("/{id}")
    @PreAuthorize("@permissionService.has('PATIENT_VIEW')")
    @Operation(summary = "Get prescription list by ID", description = "Retrieves a specific prescription list by its UUID")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Successfully retrieved prescription list"),
            @ApiResponse(responseCode = "404", description = "Prescription list not found")
    })
    public PrescriptionListResponse getById(
            @Parameter(description = "Prescription list UUID") @PathVariable UUID id) {
        return prescriptionListMapper.toResponse(listService.getById(id));
    }

    @PreAuthorize("@permissionService.has('PRESCRIPTION_LIST_CREATE')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create prescription list", description = "Creates a new prescription list for a patient. Requires PRESCRIPTION_LIST_CREATE permission (DOCTOR by default).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Prescription list created successfully"),
            @ApiResponse(responseCode = "400", description = "Invalid request body"),
            @ApiResponse(responseCode = "403", description = "Forbidden - insufficient permissions")
    })
    public PrescriptionListResponse create(
            @Valid @RequestBody PrescriptionListCreateRequest req) {
        return prescriptionListMapper.toResponse(listService.create(Long.parseLong(req.getPatientId())));
    }

    @PreAuthorize("@permissionService.has('PRESCRIPTION_CREATE')")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete prescription list", description = "Soft-deletes a prescription list. Requires DOCTOR or HEAD_OF_DEPARTMENT role.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Prescription list deleted successfully"),
            @ApiResponse(responseCode = "404", description = "Prescription list not found")
    })
    public void delete(@PathVariable UUID id) {
        listService.delete(id);
    }

    @PreAuthorize("@permissionService.has('PRESCRIPTION_CREATE')")
    @PostMapping("/{id}/close")
    @Operation(summary = "Close prescription list", description = "Marks a prescription list as closed. Requires DOCTOR or HEAD_OF_DEPARTMENT role.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Prescription list closed successfully"),
            @ApiResponse(responseCode = "400", description = "Cannot close - prescription not in valid state")
    })
    public PrescriptionListResponse close(@PathVariable UUID id) {
        listService.close(id);
        return prescriptionListMapper.toResponse(listService.getById(id));
    }

    @GetMapping("/{listId}/antibiotics")
    @PreAuthorize("@permissionService.has('PATIENT_VIEW') and @permissionService.has('MODULE_MEDICATION_ACCESS')")
    @Operation(summary = "Dated antibiotic plans and confirmed administrations for one admission")
    public AntibioticReport antibiotics(@PathVariable UUID listId) {
        PrescriptionList list = listService.getById(listId);
        var plans = listService.reportPlans(list);
        if (plans.stream().anyMatch(AntibioticReport.Plan::missingCategory)) {
            var imported = legacyImports.importedIds(list.getPatientId());
            if (!imported.isEmpty()) {
                plans = medicineCategoryResolver.resolveReportCategories(plans, imported);
            }
        }
        var ids = plans.stream().filter(AntibioticReport.Plan::antibiotic)
                .map(AntibioticReport.Plan::partId).toList();
        return AntibioticReport.from(list.getPatientId(), list.getHospitalizationId(), list.getId(),
                plans, executionService.latestByDayPartIds(ids));
    }

    @GetMapping("/{listId}/items")
    @PreAuthorize("@permissionService.has('PATIENT_VIEW')")
    @Operation(summary = "Get prescription items", description = "Retrieves all medicine items for a prescription list")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Successfully retrieved items"),
            @ApiResponse(responseCode = "404", description = "Prescription list not found")
    })
    public List<PrescriptionItemResponse> getItems(@PathVariable UUID listId) {
        List<PrescriptionItem> items = itemService.getByList(listId);
        // Attach the latest execution per day part in ONE batched query (no N+1).
        List<UUID> partIds = new ArrayList<>();
        for (PrescriptionItem item : items) {
            if (item.getDays() == null) {
                continue;
            }
            for (PrescriptionItemDay day : item.getDays()) {
                if (Boolean.TRUE.equals(day.getDeleted()) || day.getDayParts() == null) {
                    continue;
                }
                for (PrescriptionDayPart part : day.getDayParts()) {
                    if (!Boolean.TRUE.equals(part.getDeleted()) && part.getId() != null) {
                        partIds.add(part.getId());
                    }
                }
            }
        }
        Map<UUID, PrescriptionExecution> executionsByPartId = executionService.latestByDayPartIds(partIds);
        return items.stream()
                .map(item -> {
                    PrescriptionItemResponse response = prescriptionItemMapper.toResponse(item);
                    prescriptionItemMapper.mapDayParts(item, response, executionsByPartId);
                    return response;
                })
                .toList();
    }

    @PreAuthorize("@permissionService.has('PRESCRIPTION_CREATE')")
    @PostMapping("/{listId}/items")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add medicine item", description = "Adds a new medicine item to the prescription list. Creates 21-day grid automatically.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Medicine item added successfully"),
            @ApiResponse(responseCode = "400", description = "Invalid request body")
    })
    public PrescriptionItemResponse addItem(
            @PathVariable UUID listId,
            @Valid @RequestBody PrescriptionItemAddRequest req) {
        // The medicine category and package come from MIS only (#467, #474) -
        // never from the client. They are resolved with ONE catalog call BEFORE
        // the write transaction opens, because a MIS round trip must not run
        // inside it (#383).
        MedicineCategoryResolver.ResolvedMedicine resolved =
                medicineCategoryResolver.resolveMedicine(req.getMedicineName());
        return prescriptionItemMapper.toResponse(itemService.addItem(
                listId, req.getMedicineName(), req.getMedicineAtcCode(), req.getMedicineMethod(), req.getRegime(),
                resolved.medicineCategoryId(), resolved.medicinePackageName(), resolved.medicineCategoryName()));
    }

    @PreAuthorize("@permissionService.has('PRESCRIPTION_CREATE')")
    @DeleteMapping("/items/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Remove medicine item", description = "Removes a medicine item from the prescription list")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Medicine item removed successfully"),
            @ApiResponse(responseCode = "404", description = "Medicine item not found")
    })
    public void removeItem(@PathVariable UUID itemId) {
        itemService.removeItem(itemId);
    }

    @PreAuthorize("@permissionService.has('PRESCRIPTION_CREATE')")
    @PostMapping("/items/{itemId}/days")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Extend medicine item", description = "Appends consecutive empty days atomically (42 total maximum). Without a body adds one day. expectedEnd checks the current last date.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Day added successfully, updated medicine item returned"),
            @ApiResponse(responseCode = "403", description = "Forbidden - insufficient permissions"),
            @ApiResponse(responseCode = "404", description = "Medicine item not found")
    })
    public PrescriptionItemResponse addDay(@PathVariable UUID itemId,
            @RequestBody(required = false) DayExtension extension) {
        if (extension == null) {
            itemService.addDay(itemId);
        } else {
            itemService.addDays(itemId, extension.count(), extension.expectedEnd());
        }
        return prescriptionItemMapper.toResponse(itemService.getListItem(itemId));
    }

    public record DayExtension(int count, LocalDate expectedEnd) {}

    @PreAuthorize("@permissionService.has('PRESCRIPTION_CREATE')")
    @DeleteMapping("/items/{itemId}/days/{dayId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Remove day from medicine item", description = "Soft-deletes a single day from a medicine item. Blocked if any day part is completed, or if it is the last remaining day of the item. Requires DOCTOR or HEAD_OF_DEPARTMENT role (PRESCRIPTION_CREATE permission).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Day removed successfully"),
            @ApiResponse(responseCode = "403", description = "Forbidden - insufficient permissions"),
            @ApiResponse(responseCode = "404", description = "Medicine item or day not found"),
            @ApiResponse(responseCode = "422", description = "Business rule violated - day contains completed prescriptions or is the last remaining day")
    })
    public void removeDay(@PathVariable UUID itemId, @PathVariable UUID dayId) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Long currentUserId = (Long) auth.getCredentials();
        itemService.removeDay(itemId, dayId, currentUserId);
    }

    @PreAuthorize("@permissionService.has('PRESCRIPTION_CREATE')")
    @PutMapping("/day-parts/{dayPartId}/plan")
    @Operation(summary = "Plan dose for day part", description = "Plans a specific dose for a day part. Requires DOCTOR or HEAD_OF_DEPARTMENT role.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Dose planned successfully"),
            @ApiResponse(responseCode = "400", description = "Invalid dose value")
    })
    public PrescriptionDayPartResponse planDose(
            @PathVariable UUID dayPartId,
            @Valid @RequestBody PrescriptionDoseRequest req) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Long currentUserId = (Long) auth.getCredentials();
        UUID currentUserUuid = UUID.nameUUIDFromBytes(currentUserId.toString().getBytes());
        return prescriptionDayPartMapper.toResponse(itemService.planDose(dayPartId, req.getDose(), currentUserUuid, currentUserId));
    }

    /**
     * Completes a day part through the same two-person path as
     * {@code POST /day-parts/{id}/execute}.
     *
     * <p>This endpoint used to set {@code isCompleted} directly, with no
     * second-person authentication and no {@code PrescriptionExecution} row, so a
     * single nurse could bypass the server-owned 2P dose rule by calling this
     * instead of {@code execute} (issue #359). It now delegates to
     * {@code PrescriptionExecutionService.execute}, so the rule has exactly one
     * implementation and no execution record can be skipped.
     */
    @PreAuthorize("@permissionService.has('PRESCRIPTION_EXECUTE')")
    @PutMapping("/day-parts/{dayPartId}/complete")
    @Operation(summary = "Complete day part", description = "Completes a day part. Requires the same two-person authentication as the execute endpoint: a different nurse's login and password. Creates the execution record.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Day part completed successfully"),
            @ApiResponse(responseCode = "400", description = "Completion failed - invalid second-person credentials, same person, or non-nurse second person")
    })
    public PrescriptionDayPartResponse completeDose(
            @PathVariable UUID dayPartId,
            @Valid @RequestBody PrescriptionExecuteRequest req) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Long currentUserId = (Long) auth.getCredentials();
        String currentUserLogin = (String) auth.getPrincipal();
        PrescriptionExecution executed = executionService.execute(dayPartId, currentUserId, currentUserLogin,
                req.getActualDose(), req.getSecondPersonLogin(), req.getSecondPersonPassword(),
                req.getAdministeredAt(), req.getDispensedAt());
        return prescriptionDayPartMapper.toResponse(executed.getDayPart(), executed);
    }

    @PreAuthorize("@permissionService.has('PRESCRIPTION_CREATE')")
    @PutMapping("/day-parts/{dayPartId}/cancel")
    @Operation(summary = "Cancel medication («Відмінити препарат»)", description = "Marks a planned day part as cancelled (isPlannedFinished). Only a planned, non-completed part can be cancelled. Requires DOCTOR or HEAD_OF_DEPARTMENT role.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Planned dose cancelled successfully"),
            @ApiResponse(responseCode = "422", description = "Business rule violated - part is not planned or already completed/cancelled")
    })
    public PrescriptionDayPartResponse cancelDose(@PathVariable UUID dayPartId) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Long currentUserId = (Long) auth.getCredentials();
        UUID currentUserUuid = UUID.nameUUIDFromBytes(currentUserId.toString().getBytes());
        return prescriptionDayPartMapper.toResponse(itemService.markPlannedFinished(dayPartId, currentUserUuid, currentUserId));
    }

    @PreAuthorize("@permissionService.has('PRESCRIPTION_CREATE')")
    @PutMapping("/day-parts/{dayPartId}/replan")
    @Operation(summary = "Restore cancelled dose to planned («Повернути у Заплановано»)", description = "Returns a cancelled (isPlannedFinished) day part to the planned state, keeping the retained dose. Requires DOCTOR or HEAD_OF_DEPARTMENT role.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Cancelled dose restored to planned successfully"),
            @ApiResponse(responseCode = "403", description = "Forbidden - insufficient permissions"),
            @ApiResponse(responseCode = "404", description = "Day part not found"),
            @ApiResponse(responseCode = "422", description = "Business rule violated - part is not cancelled or is completed")
    })
    public PrescriptionDayPartResponse replanDose(@PathVariable UUID dayPartId) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Long currentUserId = (Long) auth.getCredentials();
        UUID currentUserUuid = UUID.nameUUIDFromBytes(currentUserId.toString().getBytes());
        return prescriptionDayPartMapper.toResponse(itemService.restoreToPlanned(dayPartId, currentUserUuid, currentUserId));
    }

    @PreAuthorize("@permissionService.has('PRESCRIPTION_CREATE')")
    @PutMapping("/day-parts/{dayPartId}/cancel-assignment")
    @Operation(summary = "Cancel day-period assignment («Відмінити це призначення»)", description = "Resets exactly one day-period cell to the unplanned state (all flags false, dose cleared). Sibling cells are untouched. Completed parts cannot be unassigned. Requires DOCTOR or HEAD_OF_DEPARTMENT role.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Day-period assignment cancelled successfully"),
            @ApiResponse(responseCode = "403", description = "Forbidden - insufficient permissions"),
            @ApiResponse(responseCode = "404", description = "Day part not found"),
            @ApiResponse(responseCode = "422", description = "Business rule violated - part is completed")
    })
    public PrescriptionDayPartResponse cancelAssignment(@PathVariable UUID dayPartId) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Long currentUserId = (Long) auth.getCredentials();
        return prescriptionDayPartMapper.toResponse(itemService.cancelAssignment(dayPartId, currentUserId));
    }

    @PreAuthorize("@permissionService.has('PRESCRIPTION_EXECUTE')")
    @PostMapping("/day-parts/{dayPartId}/execute")
    @Operation(summary = "Execute dose", description = "Executes a dose for a day part. Requires NURSE or HEAD_OF_DEPARTMENT role. Requires 2-person authentication with a different nurse's credentials.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Dose executed successfully"),
            @ApiResponse(responseCode = "400", description = "Execution failed - invalid second-person credentials or same person")
    })
    public void executeDose(
            @PathVariable UUID dayPartId,
            @Valid @RequestBody PrescriptionExecuteRequest req) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Long currentUserId = (Long) auth.getCredentials();
        String currentUserLogin = (String) auth.getPrincipal();
        executionService.execute(dayPartId, currentUserId, currentUserLogin,
                req.getActualDose(), req.getSecondPersonLogin(), req.getSecondPersonPassword(),
                req.getAdministeredAt(), req.getDispensedAt());
    }

    @PreAuthorize("@permissionService.has('PRESCRIPTION_ACTUAL_TIME_EDIT')")
    @PutMapping("/executions/{executionId}/actual-time")
    @Operation(summary = "Correct actual time", description = "Corrects the recorded actual administration/dispensing time of an executed dose. Requires PRESCRIPTION_ACTUAL_TIME_EDIT. Mandatory reason; optimistic lock via version.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Actual time corrected"),
            @ApiResponse(responseCode = "400", description = "Invalid request value"),
            @ApiResponse(responseCode = "403", description = "Missing permission"),
            @ApiResponse(responseCode = "404", description = "Execution not found"),
            @ApiResponse(responseCode = "409", description = "Version conflict"),
            @ApiResponse(responseCode = "422", description = "Business rule violation")
    })
    public PrescriptionDayPartResponse correctActualTime(
            @PathVariable UUID executionId,
            @Valid @RequestBody PrescriptionActualTimeUpdateRequest req) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Long currentUserId = (Long) auth.getCredentials();
        String currentUserLogin = (String) auth.getPrincipal();
        PrescriptionExecution executed = executionService.updateActualTime(
                executionId, currentUserId, currentUserLogin,
                req.getAdministeredAt(), req.getDispensedAt(), req.getReason(), req.getVersion());
        return prescriptionDayPartMapper.toResponse(executed.getDayPart(), executed);
    }

    @GetMapping("/medicine-catalog")
    @PreAuthorize("@permissionService.has('PATIENT_VIEW')")
    @Operation(summary = "Search medicine catalog",
            description = "Reads the live medicine catalog from MIS (real mode: spiMedicineItemKindDetails). No local cache; see #258.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Successfully retrieved medicine catalog")
    })
    public List<MedicineCatalogResponse> searchMedicineCatalog(
            @Parameter(description = "Search keyword (optional)") @RequestParam(required = false) String keyword) {
        List<MedicineCatalogResponse> catalog = misService.searchMedicineCatalog(keyword == null ? "" : keyword).stream()
                .map(medicineCatalogMapper::toResponse)
                .toList();
        final int resultCount = catalog.size();
        auditEmitter.emit("platform", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.USER_ACTIVITY)
                .module("platform")
                .functionalArea("mis")
                .action("platform.mis.catalog.view")
                .actionType(ActionType.CATALOG_VIEW)
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .affectedRecords(resultCount)
                .source(AuditEvent.AuditSource.API)
                .build());
        return catalog;
    }

    @GetMapping("/{id}/pdf/info")
    @PreAuthorize("@permissionService.has('PATIENT_VIEW')")
    @Operation(summary = "Prescription PDF batch info (Form 003-4/о)",
            description = "Returns the page count and deterministic ZIP file name for the list. "
                    + "One page of the form is one PDF file; the batch endpoint below returns them all.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Batch info returned"),
            @ApiResponse(responseCode = "404", description = "Prescription list not found")
    })
    public PrescriptionPdfInfoResponse pdfInfo(@PathVariable UUID id) {
        PrescriptionPdfService.PdfBatchInfo info = prescriptionPdfService.info(id);
        return new PrescriptionPdfInfoResponse(info.pages(), info.fileName());
    }

    @PostMapping(value = "/{id}/pdf/document", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("@permissionService.has('PATIENT_VIEW')")
    @Operation(summary = "Generate one weekly Form 003-4/о PDF; 204 when there are no printable orders")
    public ResponseEntity<byte[]> pdfDocument(@PathVariable UUID id, @RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {
        LocalDate start = printDate(from), end = printDate(to);
        if ((start == null) != (end == null) || (start != null && start.isAfter(end))) {
            throw new BadRequestException("Передайте обидві межі періоду в календарному порядку.");
        }
        Long actor = (Long) SecurityContextHolder.getContext().getAuthentication().getCredentials();
        var document = prescriptionPdfService.document(id, actor, start, end);
        if (document.info().pages() == 0) {
            return ResponseEntity.noContent().header("X-Total-Pages", "0").header("Cache-Control", "no-store").build();
        }
        return ResponseEntity.ok().header("Cache-Control", "no-store").header("X-Content-Type-Options", "nosniff")
                .header("X-Total-Pages", String.valueOf(document.info().pages()))
                .header("Content-Disposition", "attachment; filename=\"" + document.info().fileName() + "\"")
                .contentType(MediaType.APPLICATION_PDF).contentLength(document.content().length).body(document.content());
    }

    private static LocalDate printDate(String value) {
        if (value == null) {
            return null;
        }
        if (value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            try {
                return LocalDate.parse(value);
            } catch (DateTimeParseException ignored) {
                // Invalid calendar date, including leap days.
            }
        }
        throw new BadRequestException("Дата має бути у форматі yyyy-MM-dd.");
    }

    @PostMapping(value = "/{id}/pdf/file", produces = "application/zip")
    @PreAuthorize("@permissionService.has('PATIENT_VIEW')")
    @Operation(summary = "Download prescription PDF batch (Form 003-4/о)",
            description = "Returns a ZIP with one PDF file per form sheet "
                    + "(prescription-{id}-p{NN}.pdf, no PII in names). Never truncated to the first page.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "ZIP batch returned"),
            @ApiResponse(responseCode = "404", description = "Prescription list not found")
    })
    public ResponseEntity<byte[]> pdfFile(@PathVariable UUID id) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Long currentUserId = (Long) auth.getCredentials();
        var batch = prescriptionPdfService.generateZipBatch(id, currentUserId);
        PrescriptionPdfService.PdfBatchInfo info = batch.info();
        byte[] zip = batch.content();
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .header("X-Total-Pages", String.valueOf(info.pages()))
                .header("Content-Disposition", "attachment; filename=\"" + info.fileName() + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(zip.length)
                .body(zip);
    }

    @PostMapping(value = "/{id}/pdf/pages/{pageIndex}", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("@permissionService.has('PATIENT_VIEW')")
    @Operation(summary = "Download one prescription PDF sheet (Form 003-4/о)",
            description = "Returns a single form sheet (0-based pageIndex) for in-module printing. "
                    + "Filenames carry no PII.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "PDF sheet returned"),
            @ApiResponse(responseCode = "404", description = "Prescription list or page not found")
    })
    public ResponseEntity<byte[]> pdfPage(@PathVariable UUID id, @PathVariable int pageIndex) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Long currentUserId = (Long) auth.getCredentials();
        byte[] pdf = prescriptionPdfService.generatePage(id, pageIndex, currentUserId);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Disposition",
                        "attachment; filename=\"" + PrescriptionPdfService.pageFileName(id, pageIndex) + "\"")
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(pdf.length)
                .body(pdf);
    }

}
