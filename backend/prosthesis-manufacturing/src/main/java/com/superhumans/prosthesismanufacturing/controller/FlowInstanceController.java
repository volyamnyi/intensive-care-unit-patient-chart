package com.superhumans.prosthesismanufacturing.controller;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.service.PermissionService;
import com.superhumans.prosthesismanufacturing.dto.BrakCreateRequest;
import com.superhumans.prosthesismanufacturing.dto.BrakEventResponse;
import com.superhumans.prosthesismanufacturing.dto.BranchResponse;
import com.superhumans.prosthesismanufacturing.dto.EvidenceFileResponse;
import com.superhumans.prosthesismanufacturing.dto.FailureSnapshotResponse;
import com.superhumans.prosthesismanufacturing.dto.FlowInstanceResponse;
import com.superhumans.prosthesismanufacturing.dto.FlowInstancePageResponse;
import com.superhumans.prosthesismanufacturing.dto.DelegationTransferPageResponse;
import com.superhumans.prosthesismanufacturing.dto.InstanceCreateRequest;
import com.superhumans.prosthesismanufacturing.dto.PauseRequest;
import com.superhumans.prosthesismanufacturing.dto.ResourceUsageResponse;
import com.superhumans.prosthesismanufacturing.dto.StepCompleteRequest;
import com.superhumans.prosthesismanufacturing.dto.StepExecutionResponse;
import com.superhumans.prosthesismanufacturing.dto.StepNotePatchRequest;
import com.superhumans.prosthesismanufacturing.dto.FailRequest;
import com.superhumans.prosthesismanufacturing.entity.EvidenceFile;
import com.superhumans.prosthesismanufacturing.entity.FlowInstance;
import com.superhumans.prosthesismanufacturing.service.BrakService;
import com.superhumans.prosthesismanufacturing.service.DelegationService;
import com.superhumans.prosthesismanufacturing.service.EvidenceFileService;
import com.superhumans.prosthesismanufacturing.service.FlowInstanceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/prosthesis-manufacturing/instances")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Tag(name = "Flow instances", description = "Technological process execution lifecycle")
public class FlowInstanceController {

    FlowInstanceService instanceService;
    EvidenceFileService evidenceFileService;
    BrakService brakService;
    DelegationService delegationService;
    CurrentUser currentUser;
    DomainAuditEmitter auditEmitter;
    PermissionService permissionService;

    @PostMapping
    @PreAuthorize("@permissionService.has('PROSTHETICS_INSTANCE_CREATE')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a new flow instance for an order")
    public FlowInstanceResponse create(@Valid @RequestBody InstanceCreateRequest request) {
        return instanceService.create(request, currentUser.userId());
    }

    @GetMapping
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "List instances (prosthetist sees only own)")
    public List<FlowInstanceResponse> list(@RequestParam(required = false) Long assignee,
                                           @RequestParam(required = false) String status) {
        Long effectiveAssignee = effectiveAssignee(assignee);
        return instanceService.list(effectiveAssignee, status);
    }

    @GetMapping("/page")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "List instances with bounded pagination (prosthetist sees only own)")
    public FlowInstancePageResponse listPage(
            @RequestParam(required = false) Long assignee,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return instanceService.listPage(effectiveAssignee(assignee), status, page, size, patientView());
    }

    /** Patient identifiers are only exposed to callers holding PATIENT_VIEW (#411). */
    private boolean patientView() {
        return permissionService.has(Codes.PATIENT_VIEW);
    }

    private Long effectiveAssignee(Long requestedAssignee) {
        if (!currentUser.canViewAllInstances()) {
            return currentUser.userId();
        }
        return requestedAssignee;
    }

    @GetMapping("/{id}")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "Get instance (owner or prosthetics admin)")
    @org.springframework.transaction.annotation.Transactional
    public FlowInstanceResponse get(@PathVariable UUID id) {
        FlowInstanceResponse instance = instanceService.get(id, currentUser.userId(),
                currentUser.canViewAllInstances());
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.USER_ACTIVITY)
                .module("prosthetics")
                .functionalArea("instance")
                .action("prosthetics.instance.view")
                .actionType(ActionType.VIEW)
                .target(new AuditEvent.AuditTarget("FlowInstance", id.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.API)
                .build());
        return instance;
    }

    @GetMapping("/{id}/snapshot")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "Get the immutable template snapshot of the instance")
    @org.springframework.transaction.annotation.Transactional
    public Map<String, Object> getSnapshot(@PathVariable UUID id) {
        Map<String, Object> snapshot = instanceService.getSnapshot(id, currentUser.userId(),
                currentUser.canViewAllInstances());
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.USER_ACTIVITY)
                .module("prosthetics")
                .functionalArea("instance")
                .action("prosthetics.instance.snapshot.view")
                .actionType(ActionType.SNAPSHOT_VIEW)
                .target(new AuditEvent.AuditTarget("FlowInstance", id.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.API)
                .build());
        return snapshot;
    }

    @PostMapping("/{id}/start")
    @PreAuthorize("@permissionService.has('PROSTHETICS_STEP_COMPLETE')")
    @Operation(summary = "Start the process (moves to first step)")
    public FlowInstanceResponse start(@PathVariable UUID id) {
        return instanceService.start(id, currentUser.userId());
    }

    @PostMapping("/{id}/steps/{executionId}/complete")
    @PreAuthorize("@permissionService.has('PROSTHETICS_STEP_COMPLETE')")
    @Operation(summary = "Complete the current step (server-side hard-block validation)")
    public FlowInstanceResponse completeStep(@PathVariable UUID id, @PathVariable UUID executionId,
                                             @Valid @RequestBody StepCompleteRequest request) {
        return instanceService.completeStep(id, executionId, request, currentUser.userId());
    }

    @PostMapping("/{id}/backward")
    @PreAuthorize("@permissionService.has('PROSTHETICS_STEP_COMPLETE')")
    @Operation(summary = "Move back to the previous step of the current stage")
    public FlowInstanceResponse backward(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID expectedStepId) {
        return instanceService.backward(id, currentUser.userId(), expectedStepId);
    }

    @GetMapping("/{id}/step-executions")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "List step executions of the instance")
    public List<StepExecutionResponse> listExecutions(@PathVariable UUID id) {
        return instanceService.listExecutions(id, currentUser.userId(), currentUser.canViewAllInstances());
    }

    @PatchMapping("/{id}/step-executions/{executionId}")
    @PreAuthorize("@permissionService.has('PROSTHETICS_STEP_COMPLETE')")
    @Operation(summary = "Update note for a step execution (IN_PROGRESS only)")
    public StepExecutionResponse updateNote(@PathVariable UUID id, @PathVariable UUID executionId,
                                            @Valid @RequestBody StepNotePatchRequest request) {
        return instanceService.updateNote(id, executionId, request.getNote(), currentUser.userId());
    }

    @GetMapping("/{id}/resources")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "List resource usage records of the instance")
    public List<ResourceUsageResponse> listResources(@PathVariable UUID id) {
        return instanceService.listResources(id, currentUser.userId(), currentUser.canViewAllInstances());
    }

    @GetMapping("/{id}/failure-snapshot")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "Get the immutable failure snapshot of a failed instance")
    public FailureSnapshotResponse getFailureSnapshot(@PathVariable UUID id) {
        return instanceService.getFailureSnapshot(id, currentUser.userId(), currentUser.canViewAllInstances());
    }

    @PostMapping("/{id}/pause")
    @PreAuthorize("@permissionService.has('PROSTHETICS_PAUSE_RESUME')")
    @Operation(summary = "Pause the instance with a pause category")
    public FlowInstanceResponse pause(@PathVariable UUID id, @Valid @RequestBody PauseRequest request) {
        return instanceService.pause(id, request, currentUser.userId());
    }

    @PostMapping("/{id}/resume")
    @PreAuthorize("@permissionService.has('PROSTHETICS_PAUSE_RESUME')")
    @Operation(summary = "Resume a paused instance")
    public FlowInstanceResponse resume(@PathVariable UUID id) {
        return instanceService.resume(id, currentUser.userId());
    }

    @PostMapping("/{id}/fail")
    @PreAuthorize("@permissionService.has('PROSTHETICS_STEP_COMPLETE')")
    @Operation(summary = "Mark instance as failed and create a failure snapshot")
    public FlowInstanceResponse fail(@PathVariable UUID id, @Valid @RequestBody FailRequest request) {
        return instanceService.fail(id, request.getCategory(), request.getDescription(),
                request.getSnapshot(), currentUser.userId());
    }

    @PostMapping(value = "/{id}/evidence", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@permissionService.has('PROSTHETICS_STEP_COMPLETE')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Upload evidence file (image or PDF, up to 10 MB)")
    public EvidenceFileResponse uploadEvidence(@PathVariable UUID id,
                                               @RequestParam UUID executionId,
                                               @RequestParam("file") MultipartFile file) {
        return evidenceFileService.upload(id, executionId, file, currentUser.userId());
    }

    @GetMapping("/{id}/evidence")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "List evidence files for a step execution")
    @org.springframework.transaction.annotation.Transactional
    public List<EvidenceFileResponse> listEvidence(@PathVariable UUID id,
                                                   @RequestParam UUID executionId) {
        List<EvidenceFileResponse> files = evidenceFileService.listByExecution(id, executionId,
                currentUser.userId(), currentUser.canViewAllInstances());
        final int resultCount = files.size();
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.USER_ACTIVITY)
                .module("prosthetics")
                .functionalArea("evidence")
                .action("prosthetics.evidence.list.view")
                .actionType(ActionType.LIST_VIEW)
                .target(new AuditEvent.AuditTarget("FlowInstance", id.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .affectedRecords(resultCount)
                .source(AuditEvent.AuditSource.API)
                .build());
        return files;
    }

    @DeleteMapping("/{id}/evidence/{fileId}")
    @PreAuthorize("@permissionService.has('PROSTHETICS_STEP_COMPLETE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete evidence file (owner, IN_PROGRESS only)")
    public void deleteEvidence(@PathVariable UUID id, @PathVariable UUID fileId) {
        evidenceFileService.delete(id, fileId, currentUser.userId());
    }

    @GetMapping("/{id}/evidence/{fileId}")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "Download evidence file (owner or prosthetics admin)")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<ByteArrayResource> downloadEvidence(@PathVariable UUID id,
                                                              @PathVariable UUID fileId) {
        EvidenceFile evidence = evidenceFileService.download(fileId, currentUser.userId(),
                currentUser.canViewAllInstances());
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.USER_ACTIVITY)
                .module("prosthetics")
                .functionalArea("evidence")
                .action("prosthetics.evidence.download")
                .actionType(ActionType.DOWNLOAD)
                .target(new AuditEvent.AuditTarget("EvidenceFile", fileId.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.API)
                .build());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + evidence.getFileName() + "\"")
                .contentType(MediaType.parseMediaType(evidence.getMimeType()))
                .contentLength(evidence.getSizeBytes())
                .body(new ByteArrayResource(evidence.getFileData()));
    }

    @PostMapping("/{id}/pdf")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "Generate and download final or failure report PDF")
    public ResponseEntity<ByteArrayResource> generateReport(@PathVariable UUID id) {
        final byte[] pdf;
        try {
            pdf = instanceService.generateReport(id, currentUser.userId(),
                    currentUser.canViewAllInstances());
        } catch (IllegalStateException renderFailure) {
            auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                    .actor(AuditActorResolver.fromCurrentContext())
                    .eventClass(EventClass.BUSINESS)
                    .module("prosthetics")
                    .functionalArea("report")
                    .action("prosthetics.report.generate")
                    .actionType(ActionType.GENERATE)
                    .target(new AuditEvent.AuditTarget("FlowInstance", id.toString(), null))
                    .outcome(AuditEvent.AuditOutcome.FAILURE)
                    .errorCode("PROSTHETICS_PDF_RENDER_FAILED")
                    .source(AuditEvent.AuditSource.API)
                    .build());
            throw renderFailure;
        }
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.USER_ACTIVITY)
                .module("prosthetics")
                .functionalArea("report")
                .action("prosthetics.report.download")
                .actionType(ActionType.DOWNLOAD)
                .target(new AuditEvent.AuditTarget("FlowInstance", id.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.API)
                .build());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"report_" + id + ".pdf\"")
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(pdf.length)
                .body(new ByteArrayResource(pdf));
    }

    @PostMapping("/{id}/brak")
    @PreAuthorize("@permissionService.has('PROSTHETICS_STEP_COMPLETE')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Fix brak at step e0000028 (stage 6) or e0000032 (stage 9) and create branch to allowed stage")
    public BranchResponse createBrak(@PathVariable UUID id, @Valid @RequestBody BrakCreateRequest request) {
        return brakService.createBrakAndBranch(id, request, currentUser.userId());
    }

    @GetMapping("/{id}/brak-events")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "List brak events of the instance")
    public List<BrakEventResponse> listBrakEvents(@PathVariable UUID id) {
        return brakService.listBrakEvents(id, currentUser.userId(), currentUser.canViewAllInstances());
    }

    @GetMapping("/{id}/branches")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "List child branches of the instance")
    public List<FlowInstanceResponse> listBranches(@PathVariable UUID id) {
        return brakService.listBranches(id, currentUser.userId(), currentUser.canViewAllInstances());
    }

    @GetMapping("/{id}/transfers")
    @PreAuthorize("@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')")
    @Operation(summary = "Scoped delegation history of the instance (no AUDIT_ACCESS required)")
    public DelegationTransferPageResponse transfers(@PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return delegationService.transfers(
                id, currentUser.userId(), currentUser.canViewAllInstances(), page, size);
    }

    /**
     * Permission codes for this controller, taken from the allowlisted
     * {@code PermissionCodes} SPI (#427 item 2) — no literals, no drift.
     */
    static final class Codes {
        static final String PATIENT_VIEW =
                com.superhumans.entity.core.PermissionCodes.PROSTHETICS_PRODUCTION_PATIENT_VIEW;

        private Codes() {
        }
    }
}
