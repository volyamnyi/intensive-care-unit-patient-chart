package com.superhumans.prosthesismanufacturing.service;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.superhumans.exception.BadRequestException;
import com.superhumans.exception.NotFoundException;
import com.superhumans.exception.VersionConflictException;
import com.superhumans.prosthesismanufacturing.dto.FlowInstanceResponse;
import com.superhumans.prosthesismanufacturing.dto.FlowInstancePageResponse;
import com.superhumans.prosthesismanufacturing.dto.FailureSnapshotResponse;
import com.superhumans.prosthesismanufacturing.dto.InstanceCreateRequest;
import com.superhumans.prosthesismanufacturing.dto.PauseRequest;
import com.superhumans.prosthesismanufacturing.dto.ResourceUsageRequest;
import com.superhumans.prosthesismanufacturing.dto.ResourceUsageResponse;
import com.superhumans.prosthesismanufacturing.dto.StepCompleteRequest;
import com.superhumans.prosthesismanufacturing.dto.StepExecutionResponse;
import com.superhumans.prosthesismanufacturing.entity.FlowInstance;
import com.superhumans.prosthesismanufacturing.entity.FlowTemplate;
import com.superhumans.prosthesismanufacturing.entity.FlowInstanceStatus;
import com.superhumans.prosthesismanufacturing.entity.PauseCategory;
import com.superhumans.prosthesismanufacturing.entity.ProstheticsOrder;
import com.superhumans.prosthesismanufacturing.entity.ProstheticsPatient;
import com.superhumans.prosthesismanufacturing.entity.ResourceUsage;
import com.superhumans.prosthesismanufacturing.entity.StepExecution;
import com.superhumans.prosthesismanufacturing.entity.StepExecutionStatus;
import com.superhumans.prosthesismanufacturing.entity.TemplateStatus;
import com.superhumans.prosthesismanufacturing.mapper.FlowInstanceMapper;
import com.superhumans.prosthesismanufacturing.repository.FlowInstanceRepository;
import com.superhumans.prosthesismanufacturing.repository.FlowTemplateRepository;
import com.superhumans.prosthesismanufacturing.repository.ProstheticsOrderRepository;
import com.superhumans.prosthesismanufacturing.repository.ResourceUsageRepository;
import com.superhumans.prosthesismanufacturing.repository.StepExecutionRepository;
import com.superhumans.prosthesismanufacturing.service.TemplateSnapshotParser.SnapshotElement;
import com.superhumans.prosthesismanufacturing.service.TemplateSnapshotParser.SnapshotStage;
import com.superhumans.prosthesismanufacturing.service.TemplateSnapshotParser.SnapshotStep;
import com.superhumans.prosthesismanufacturing.service.TemplateSnapshotParser.SnapshotTemplate;
import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.DataClass;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditChanges;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.service.AuditService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import lombok.experimental.FieldDefaults;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class FlowInstanceService {

    static final int DEFAULT_INSTANCE_PAGE_SIZE = 50;
    static final int MAX_INSTANCE_PAGE_SIZE = 100;

    /** Transition rule for MEASUREMENT steps: at least this many filled values to proceed. */
    private static final int MIN_MEASUREMENT_VALUES = 3;

    /**
     * The lower-limb measurement step (TP-LL-02, stage 1) is fully optional
     * (issue #456): it intentionally allows advancing to the next step without
     * filling any measurement values, so the {@link #MIN_MEASUREMENT_VALUES}
     * threshold does not apply to it, and the «Стегно, R»/«Стегно, L»
     * side-selection pair rule is not enforced for it either.
     */
    private static final UUID LOWER_LIMB_MEASUREMENT_STEP_ID = UUID.fromString("e0000020-0000-0000-0000-000000000020");

    /**
     * TP-UL-02 measurement step (issue #463, prosth/039): the upper-limb
     * measurement blank (MeasurementForms.tsx) — 22 diagram keys across three
     * panels, plus the optional side selector and four millimetre fields
     * (#488). Diagram values are submitted as frontend-defined keys (not DB
     * elements), so the ≥3 rule and the approved-value type checks apply
     * strictly here, and only here.
     */
    private static final UUID UPPER_LIMB_MEASUREMENT_STEP_ID = UUID.fromString("e0000100-0000-0000-0000-000000000100");

    /**
     * TP-UL-01 measurement step (issue #488): the legacy upper-limb step now
     * uses the same frontend-key contract as TP-UL-02, so both routes share
     * the strict ≥3 diagram rule and the same side/extra-field validation.
     */
    private static final UUID LEGACY_UPPER_LIMB_MEASUREMENT_STEP_ID =
            UUID.fromString("e0000002-0000-0000-0000-000000000002");

    /**
     * The 17 common diagram keys plus five independent stump inputs for TP-UL-02.
     * Only these keys count towards the {@link #MIN_MEASUREMENT_VALUES}
     * threshold; metadata, notes, the amputation side and the four additional
     * millimetre fields never count.
     */
    private static final Set<String> UL02_STUMP_KEYS = Set.of(
            "stump_forearm_width", "stump_cast_height_at_epicondyle",
            "stump_proximal_forearm_circumference", "stump_mid_forearm_circumference",
            "stump_distal_forearm_circumference");

    private static final Set<String> UPPER_LIMB_MEASUREMENT_KEYS = Set.of(
            "chest_circumference", "axilla_circumference", "epicondyle_circumference",
            "forearm_circumference", "styloid_circumference", "acromion_to_epicondyle",
            "epicondyle_to_thumb_tip", "axilla_to_epicondyle", "epicondyle_to_styloid",
            "styloid_to_thumb_tip", "forearm_width", "cast_height_at_epicondyle",
            "proximal_circumference", "distal_circumference", "distal_forearm_circumference",
            "mid_forearm_circumference", "proximal_forearm_circumference");

    /**
     * Amputation side is an optional frontend-defined value stored in the
     * step JSON. It is deliberately a single code (not three booleans and not
     * the {@code LimbSide} enum) because the blank supports BILATERAL, which
     * the order/template enum does not (issue #488).
     */
    private static final String UPPER_LIMB_SIDE_KEY = "amputation_side";
    private static final String UPPER_LIMB_BILATERAL_KEY = "bilateral";
    private static final Set<String> UPPER_LIMB_SIDES = Set.of("R", "L", "BILATERAL");

    /**
     * Additional millimetre fields below the upper-limb blank (issue #488).
     * Every value is stored verbatim as entered — no cm↔mm conversion.
     */
    private static final Set<String> UPPER_LIMB_EXTRA_MEASUREMENT_KEYS = Set.of(
            "contralateral_forearm_length_mm",
            "contralateral_palm_circumference_mm",
            "epicondyle_cross_section_mm",
            "above_epicondyle_cross_section_mm");

    // TP-LL-02 stage 7 step 1 — soft liner: exclusive transition rule (Phase 3)
    private static final UUID SOFT_LINER_STEP_ID = UUID.fromString("e0000029-0000-0000-0000-000000000029");
    private static final String VISUAL_SOFT_LINER_KEY = "f0000214-0000-0000-0000-000000000214";
    private static final String TACTILE_SOFT_LINER_KEY = "f0000215-0000-0000-0000-000000000215";
    private static final String NOT_REQUIRED_SOFT_LINER_KEY = "f0000240-0000-0000-0000-000000000240";

    private static final Set<String> ALLOWED_FAIL_CATEGORIES = Set.of(
            "defect", "materials", "component_damage", "order_cancelled", "patient", "other");

    FlowInstanceRepository instanceRepository;
    FlowTemplateRepository templateRepository;
    ProstheticsOrderRepository orderRepository;
    ProstheticsPatientService patientService;
    StepExecutionRepository executionRepository;
    ResourceUsageRepository resourceUsageRepository;
    FlowInstanceMapper instanceMapper;
    FlowTemplateService templateService;
    FailureSnapshotService failureSnapshotService;
    ProstheticsPdfService pdfService;
    AuditService auditService;
    DomainAuditEmitter auditEmitter;
    TemplateSnapshotParser snapshotParser;
    ObjectMapper objectMapper;

    @Transactional
    public FlowInstanceResponse create(InstanceCreateRequest request, Long userId) {
        ProstheticsOrder order = orderRepository.findById(request.getOrderId())
                .orElseThrow(() -> new NotFoundException("Order not found: " + request.getOrderId()));
        var template = templateRepository.findById(request.getTemplateId())
                .orElseThrow(() -> new NotFoundException("Template not found: " + request.getTemplateId()));
        if (template.getStatus() != TemplateStatus.ACTIVE) {
            throw new BadRequestException("Only active templates can be used for new instances");
        }
        boolean duplicate = instanceRepository.findByOrderId(request.getOrderId()).stream()
                .anyMatch(i -> i.getStatus() != FlowInstanceStatus.COMPLETED
                        && i.getStatus() != FlowInstanceStatus.FAILED
                        && i.getStatus() != FlowInstanceStatus.BRANCHED);
        if (duplicate) {
            throw new BadRequestException("An active instance already exists for this order");
        }

        FlowInstance instance = FlowInstance.builder()
                .templateId(request.getTemplateId())
                .patientId(order.getPatient().getId())
                .orderId(request.getOrderId())
                .assignedUserId(userId)
                .originalAssignedUserId(userId)
                .status(FlowInstanceStatus.NEW)
                .totalActiveSeconds(0L)
                .totalIdleSeconds(0L)
                .templateSnapshot(templateService.createSnapshot(request.getTemplateId()))
                .build();
        try {
            instanceRepository.saveAndFlush(instance);
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            // TOCTOU with the pre-check above (#391): a concurrent create won
            // the race and the partial unique fired. Report the friendly
            // duplicate error instead of a misleading 409.
            throw new BadRequestException("An active instance already exists for this order");
        }
        auditService.logAction("FlowInstance", instance.getId(), "CREATE", userId);
        final UUID createdInstanceId = instance.getId();
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("prosthetics")
                .functionalArea("instance")
                .action("prosthetics.instance.create")
                .actionType(ActionType.CREATE)
                .target(new AuditEvent.AuditTarget("FlowInstance", createdInstanceId.toString(), null))
                .relatedEntities(List.of(new AuditEvent.AuditTarget(
                        "ProstheticsOrder", request.getOrderId().toString(), null)))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditChanges.statusChanged(null, "NEW")))
                .source(AuditEvent.AuditSource.API)
                .build());
        return toResponse(instance);
    }

    public FlowInstanceResponse toResponse(FlowInstance instance) {
        FlowInstanceResponse response = instanceMapper.toResponse(instance);
        if (response == null) {
            return null;
        }
        // Only the single-instance response includes the free-text explanation.
        response.setPauseNote(instance.getPauseNote());
        UUID stepId = instance.getCurrentStepId();
        if (stepId != null) {
            executionRepository.findByInstanceIdAndStepId(instance.getId(), stepId).stream()
                    .filter(e -> e.getStatus() == StepExecutionStatus.IN_PROGRESS)
                    .findFirst()
                    .ifPresent(e -> response.setCurrentExecutionId(e.getId()));
        }
        templateRepository.findById(instance.getTemplateId())
                .ifPresent(t -> response.setTemplateName(t.getName()));
        orderRepository.findById(instance.getOrderId())
                .ifPresent(o -> {
                    response.setOrderNumber(o.getOrderNumber());
                    response.setMisOrderNumber(o.getMisOrderNumber());
                    // Local PIB only — no MIS call here (#383). This mapper runs
                    // inside the caller's write transaction (create/start/
                    // advance/pause/resume/fail/completeStep) and inside the
                    // controller's read transaction on GET /instances/{id}; a
                    // roster HTTP call there would pin all four chained pool
                    // connections for the duration of the external call.
                    // The MIS-resolved name is applied by the batched list paths
                    // ({@link #toResponses}) and by the eligibility/order
                    // services, which read MIS outside any transaction.
                    response.setPatientPib(o.getPatient() == null ? null : o.getPatient().getPib());
                });
        // Surface values from completed steps so the wizard can render read-only
        // summaries of earlier steps (e.g. the measurement form carried forward
        // to «Перевірка якості гіпсового позитива»).
        Map<UUID, String> priorValues = new LinkedHashMap<>();
        executionRepository.findByInstanceId(instance.getId()).stream()
                .filter(e -> e.getStatus() == StepExecutionStatus.COMPLETED && StringUtils.hasText(e.getValues()))
                .forEach(e -> priorValues.put(e.getStepId(), e.getValues()));
        if (!priorValues.isEmpty()) {
            response.setPriorStepValues(priorValues);
        }
        if (stepId != null && StringUtils.hasText(instance.getTemplateSnapshot())) {
            try {
                SnapshotTemplate snapshot = snapshotParser.parse(instance.getTemplateSnapshot());
                SnapshotStage currentStage = findStage(snapshot, instance.getCurrentStageId());
                response.setCurrentStageName(currentStage.getName());
                SnapshotStep currentStep = findStep(currentStage, stepId);
                response.setCurrentStepName(currentStep.getName());
            } catch (BadRequestException ignored) {
                // stage/step may be absent for NEW / terminal statuses
            }
        }
        return response;
    }

    @Transactional
    public FlowInstanceResponse start(UUID instanceId, Long userId) {
        FlowInstance instance = instanceRepository.findByIdForUpdate(instanceId)
                .orElseThrow(() -> new NotFoundException("Instance not found: " + instanceId));
        requireOwner(instance, userId);
        if (instance.getStatus() != FlowInstanceStatus.NEW) {
            if (instance.getStatus() == FlowInstanceStatus.IN_PROGRESS) {
                // Idempotent start: a concurrent request already started the instance
                return toResponse(instance);
            }
            throw new BadRequestException("Instance can be started only from NEW status");
        }
        SnapshotTemplate snapshot = snapshotParser.parse(instance.getTemplateSnapshot());
        SnapshotStage firstStage = snapshot.getStages().stream()
                .min(Comparator.comparingInt(stageIndex(snapshot)))
                .orElseThrow(() -> new BadRequestException("Template has no stages"));
        SnapshotStep firstStep = firstStage.getSteps().stream()
                .min(Comparator.comparingInt(stepIndex(firstStage)))
                .orElseThrow(() -> new BadRequestException("Stage " + firstStage.getName() + " has no steps"));

        LocalDateTime now = LocalDateTime.now();
        instance.setStatus(FlowInstanceStatus.IN_PROGRESS);
        instance.setCurrentStageId(firstStage.getId());
        instance.setCurrentStepId(firstStep.getId());
        instance.setStartTime(now);
        instance.setResumedAt(now);
        instanceRepository.save(instance);

        createExecution(instance, firstStage.getId(), firstStep.getId(),
                nextAttemptNumber(instance, firstStep.getId()), now);
        auditService.logAction("FlowInstance", instance.getId(), "START", userId);
        final UUID startedInstanceId = instance.getId();
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("prosthetics")
                .functionalArea("instance")
                .action("prosthetics.instance.start")
                .actionType(ActionType.START)
                .target(new AuditEvent.AuditTarget("FlowInstance", startedInstanceId.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditChanges.statusChanged("NEW", "IN_PROGRESS")))
                .source(AuditEvent.AuditSource.API)
                .build());
        return toResponse(instance);
    }

    @Transactional
    public FlowInstanceResponse completeStep(UUID instanceId, UUID executionId, StepCompleteRequest request,
                                             Long userId) {
        FlowInstance instance = lockOwned(instanceId, userId);
        if (instance.getStatus() != FlowInstanceStatus.IN_PROGRESS) {
            throw new BadRequestException("Step can be completed only while the instance is in progress");
        }
        StepExecution execution = executionRepository.findById(executionId)
                .orElseThrow(() -> new NotFoundException("Execution not found: " + executionId));
        if (!instanceId.equals(execution.getInstance().getId())) {
            throw new BadRequestException("Execution does not belong to this instance");
        }
        if (!instance.getCurrentStepId().equals(execution.getStepId())) {
            throw new BadRequestException("Only the current step can be completed");
        }
        if (execution.getStatus() != StepExecutionStatus.IN_PROGRESS) {
            throw new BadRequestException("Execution is not in progress");
        }

        SnapshotTemplate snapshot = snapshotParser.parse(instance.getTemplateSnapshot());
        SnapshotStage stage = findStage(snapshot, instance.getCurrentStageId());
        SnapshotStep step = findStep(stage, execution.getStepId());
        validateValues(request.getValues(), step, isUpperLimbSnapshot(snapshot));

        LocalDateTime now = LocalDateTime.now();
        long activeDelta = secondsSince(execution.getStartedAt(), instance.getResumedAt(), now);
        execution.setValues(request.getValues());
        execution.setStatus(StepExecutionStatus.COMPLETED);
        execution.setCompletedAt(now);
        execution.setCompletedBy(userId);
        execution.setActiveSeconds((execution.getActiveSeconds() == null ? 0L : execution.getActiveSeconds())
                + activeDelta);
        executionRepository.save(execution);

        instance.setTotalActiveSeconds(instance.getTotalActiveSeconds() + activeDelta);
        instanceRepository.save(instance);

        saveResources(instance, execution, request.getResources(), userId);

        advance(instance, snapshot, stage, step, now, userId);
        auditService.logAction("StepExecution", execution.getId(), "COMPLETE", userId);
        UUID rootId = UUID.randomUUID();
        try (var ignored = auditEmitter.beginOperation(rootId)) {
            emitResourcesRecorded(instance, execution, request.getResources());
            final UUID completedExecutionId = execution.getId();
            auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                    .auditId(rootId)
                    .actor(AuditActorResolver.fromCurrentContext())
                    .eventClass(EventClass.BUSINESS)
                    .module("prosthetics")
                    .functionalArea("step")
                    .action("prosthetics.step.complete")
                    .actionType(ActionType.STEP_COMPLETE)
                    .target(new AuditEvent.AuditTarget(
                            "StepExecution", completedExecutionId.toString(), null))
                    .parentTarget(new AuditEvent.AuditTarget(
                            "FlowInstance", instanceId.toString(), null))
                    .outcome(AuditEvent.AuditOutcome.SUCCESS)
                    .changes(List.of(
                            AuditChanges.statusChanged("IN_PROGRESS", "COMPLETED"),
                            AuditChanges.fieldChanged("stepValues", DataClass.RESTRICTED)))
                    .source(AuditEvent.AuditSource.API)
                    .build());
        }
        return toResponse(instance);
    }

    private void emitResourcesRecorded(FlowInstance instance, StepExecution execution,
            List<ResourceUsageRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            return;
        }
        final UUID resourceExecutionId = execution.getId();
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("prosthetics")
                .functionalArea("resource")
                .action("prosthetics.resource.record")
                .actionType(ActionType.RESOURCE_RECORD)
                .target(new AuditEvent.AuditTarget(
                        "StepExecution", resourceExecutionId.toString(), null))
                .parentTarget(new AuditEvent.AuditTarget(
                        "FlowInstance", instance.getId().toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditChanges.fieldChanged("resourceUsage", DataClass.IDENTIFIER)))
                .affectedRecords(requests.size())
                .source(AuditEvent.AuditSource.API)
                .build());
    }

    @Transactional
    public FlowInstanceResponse pause(UUID instanceId, PauseRequest request, Long userId) {
        FlowInstance instance = lockOwned(instanceId, userId);
        if (instance.getStatus() != FlowInstanceStatus.IN_PROGRESS) {
            throw new BadRequestException("Only an in-progress instance can be paused");
        }
        PauseCategory category = request.getCategory();
        String templateName = snapshotParser.parse(instance.getTemplateSnapshot()).getName();
        if (category == null || !category.allowedFor(templateName)) {
            throw new BadRequestException("Оберіть причину паузи, доступну для цього процесу");
        }
        String note = category == PauseCategory.OTHER ? request.getNote() : null;
        if (category == PauseCategory.OTHER && (!StringUtils.hasText(note) || note.length() > 1000)) {
            throw new BadRequestException("Вкажіть причину паузи (до 1000 символів)");
        }
        instance.setPauseNote(note == null ? null : note.strip());
        instance.setStatus(FlowInstanceStatus.PAUSED);
        instance.setPausedAt(LocalDateTime.now());
        instance.setPauseCategory(category);
        instanceRepository.save(instance);
        auditService.logAction("FlowInstance", instance.getId(), "PAUSE", userId);
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("prosthetics")
                .functionalArea("instance")
                .action("prosthetics.instance.pause")
                .actionType(ActionType.PAUSE)
                .target(new AuditEvent.AuditTarget("FlowInstance", instanceId.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(
                        AuditChanges.statusChanged("IN_PROGRESS", "PAUSED"),
                        AuditChanges.fieldChanged("pauseCategory", DataClass.IDENTIFIER)))
                .source(AuditEvent.AuditSource.API)
                .build());
        return toResponse(instance);
    }

    @Transactional
    public FlowInstanceResponse resume(UUID instanceId, Long userId) {
        FlowInstance instance = lockOwned(instanceId, userId);
        if (instance.getStatus() != FlowInstanceStatus.PAUSED) {
            throw new BadRequestException("Only a paused instance can be resumed");
        }
        LocalDateTime now = LocalDateTime.now();
        long idleDelta = instance.getPausedAt() == null ? 0L
                : Math.max(0L, Duration.between(instance.getPausedAt(), now).getSeconds());
        instance.setTotalIdleSeconds(instance.getTotalIdleSeconds() + idleDelta);
        instance.setStatus(FlowInstanceStatus.IN_PROGRESS);
        instance.setPausedAt(null);
        instance.setPauseCategory(null);
        instance.setPauseNote(null);
        instance.setResumedAt(now);
        instanceRepository.save(instance);
        auditService.logAction("FlowInstance", instance.getId(), "RESUME", userId);
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("prosthetics")
                .functionalArea("instance")
                .action("prosthetics.instance.resume")
                .actionType(ActionType.RESUME)
                .target(new AuditEvent.AuditTarget("FlowInstance", instanceId.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditChanges.statusChanged("PAUSED", "IN_PROGRESS")))
                .source(AuditEvent.AuditSource.API)
                .build());
        return toResponse(instance);
    }

    @Transactional
    public FlowInstanceResponse backward(UUID instanceId, Long userId) {
        return backward(instanceId, userId, null);
    }

    /**
     * Step back with an optional expected-step guard (#411 item 1): a
     * double-click (or a stale UI) resends the same request after the first
     * call already moved the instance — when the caller states which step it
     * stands on and the instance has moved on, reject with 409 instead of
     * stepping back twice.
     */
    @Transactional
    public FlowInstanceResponse backward(UUID instanceId, Long userId, UUID expectedStepId) {
        FlowInstance instance = lockOwned(instanceId, userId);
        if (instance.getStatus() != FlowInstanceStatus.IN_PROGRESS) {
            throw new BadRequestException("Повернення можливе лише під час виконання процесу");
        }
        if (expectedStepId != null && !expectedStepId.equals(instance.getCurrentStepId())) {
            throw new VersionConflictException(
                    "Step already moved — reload the process and retry");
        }
        if (instance.getCurrentStageId() == null || instance.getCurrentStepId() == null) {
            throw new BadRequestException("Поточний крок не знайдено");
        }
        SnapshotTemplate snapshot = snapshotParser.parse(instance.getTemplateSnapshot());
        SnapshotStage stage = findStage(snapshot, instance.getCurrentStageId());
        SnapshotStep step = findStep(stage, instance.getCurrentStepId());
        int stepIdx = stepIndex(stage).applyAsInt(step);
        SnapshotStep target;
        UUID targetStageId = stage.getId();
        if (stepIdx == 0) {
            int stageIdx = stageIndex(snapshot).applyAsInt(stage);
            if (stageIdx == 0) {
                throw new BadRequestException("Повернення неможливе: це перший крок процесу");
            }
            SnapshotStage prevStage = snapshot.getStages().get(stageIdx - 1);
            target = prevStage.getSteps().stream()
                    .max(Comparator.comparingInt(stepIndex(prevStage)))
                    .orElseThrow(() -> new BadRequestException(
                            "Stage " + prevStage.getName() + " has no steps"));
            targetStageId = prevStage.getId();
        } else {
            target = stage.getSteps().get(stepIdx - 1);
        }
        if (!target.isAllowBackward()) {
            throw new BadRequestException(
                    "Повернення до кроку «" + target.getName() + "» заборонено правилами шаблону");
        }

        LocalDateTime now = LocalDateTime.now();
        executionRepository.findByInstanceIdAndStepId(instance.getId(), instance.getCurrentStepId()).stream()
                .filter(e -> e.getStatus() == StepExecutionStatus.IN_PROGRESS)
                .findFirst()
                .ifPresent(e -> {
                    e.setStatus(StepExecutionStatus.CANCELLED);
                    e.setCompletedAt(now);
                    executionRepository.save(e);
                });

        int nextAttempt = nextAttemptNumber(instance, target.getId());
        instance.setCurrentStageId(targetStageId);
        instance.setCurrentStepId(target.getId());
        instanceRepository.save(instance);
        createExecution(instance, targetStageId, target.getId(), nextAttempt, now);
        auditService.logAction("FlowInstance", instance.getId(), "BACKWARD", userId);
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("prosthetics")
                .functionalArea("instance")
                .action("prosthetics.instance.backward")
                .actionType(ActionType.BACKWARD)
                .target(new AuditEvent.AuditTarget("FlowInstance", instanceId.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditChanges.fieldChanged("currentStep", DataClass.IDENTIFIER)))
                .source(AuditEvent.AuditSource.API)
                .build());
        return toResponse(instance);
    }

    @Transactional
    public StepExecutionResponse updateNote(UUID instanceId, UUID executionId, String note, Long userId) {
        FlowInstance instance = lockOwned(instanceId, userId);
        if (instance.getStatus() != FlowInstanceStatus.IN_PROGRESS
                && instance.getStatus() != FlowInstanceStatus.PAUSED) {
            throw new BadRequestException("Примітку можна редагувати лише під час виконання процесу");
        }
        StepExecution execution = executionRepository.findById(executionId)
                .orElseThrow(() -> new NotFoundException("Execution not found: " + executionId));
        if (!instanceId.equals(execution.getInstance().getId())) {
            throw new BadRequestException("Execution does not belong to this instance");
        }
        if (execution.getStatus() != StepExecutionStatus.IN_PROGRESS) {
            throw new BadRequestException("Примітку можна редагувати лише на активному кроці");
        }
        String trimmed = note == null ? null : note.trim();
        if (trimmed != null && trimmed.isEmpty()) {
            trimmed = null;
        }
        if (trimmed != null && trimmed.length() > 2000) {
            throw new BadRequestException("Примітка не повинна перевищувати 2000 символів");
        }
        execution.setNote(trimmed);
        executionRepository.save(execution);
        auditService.logAction("StepExecution", execution.getId(), "NOTE", userId);
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("prosthetics")
                .functionalArea("step")
                .action("prosthetics.step.note.update")
                .actionType(ActionType.UPDATE)
                .target(new AuditEvent.AuditTarget("StepExecution", executionId.toString(), null))
                .parentTarget(new AuditEvent.AuditTarget("FlowInstance", instanceId.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditChanges.fieldChanged("note", DataClass.NARRATIVE)))
                .source(AuditEvent.AuditSource.API)
                .build());
        return instanceMapper.toExecutionResponse(execution);
    }

    @Transactional(readOnly = true)
    public List<StepExecutionResponse> listExecutions(UUID instanceId, Long userId, boolean allowAll) {
        requireOwner(instanceId, userId, allowAll);
        return executionRepository.findByInstanceId(instanceId).stream()
                .sorted(Comparator.comparing(StepExecution::getStartedAt,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .map(instanceMapper::toExecutionResponse)
                .toList();
    }

    public List<FlowInstanceResponse> list(Long assigneeId, String status) {
        return listPage(assigneeId, status, 0, DEFAULT_INSTANCE_PAGE_SIZE, true).content();
    }

    public FlowInstancePageResponse listPage(Long assigneeId, String status, int requestedPage,
            int requestedSize) {
        return listPage(assigneeId, status, requestedPage, requestedSize, true);
    }

    /**
     * Paged, batch-enriched instance list (#411 item 3).
     *
     * <p>Enrichment is deliberately batched: one execution query, one template
     * query and one order query for the whole page instead of three per row,
     * which is what turned the old unbounded {@code findAll()} into a
     * super-linear endpoint. PIB is resolved in a single MIS roster fetch per
     * page and masked entirely unless the caller holds PATIENT_VIEW.
     *
     * @param patientView whether the caller may see patient identifiers
     */
    public FlowInstancePageResponse listPage(Long assigneeId, String status, int requestedPage,
            int requestedSize, boolean patientView) {
        int pageNumber = Math.max(0, requestedPage);
        int size = Math.min(Math.max(requestedSize, 1), MAX_INSTANCE_PAGE_SIZE);
        Sort stable = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
        Pageable pageable = PageRequest.of(pageNumber, size, stable);
        FlowInstanceStatus statusFilter = status == null ? null : FlowInstanceStatus.valueOf(status);
        Page<FlowInstance> page;
        if (assigneeId != null && statusFilter != null) {
            page = instanceRepository.findByAssignedUserIdAndStatus(assigneeId, statusFilter, pageable);
        } else if (assigneeId != null) {
            page = instanceRepository.findByAssignedUserId(assigneeId, pageable);
        } else if (statusFilter != null) {
            page = instanceRepository.findByStatus(statusFilter, pageable);
        } else {
            page = instanceRepository.findAll(pageable);
        }
        List<FlowInstanceResponse> content = toResponses(page.getContent(), patientView);
        return new FlowInstancePageResponse(content, page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }

    /** Batch equivalent of {@link #toResponse(FlowInstance)} for a whole page. */
    public List<FlowInstanceResponse> toResponses(List<FlowInstance> instances, boolean patientView) {
        if (instances == null || instances.isEmpty()) {
            return List.of();
        }
        List<FlowInstanceResponse> responses = new ArrayList<>(instances.size());
        List<UUID> instanceIds = new ArrayList<>(instances.size());
        for (FlowInstance instance : instances) {
            FlowInstanceResponse response = instanceMapper.toResponse(instance);
            responses.add(response);
            if (instance != null && response != null) {
                instanceIds.add(instance.getId());
            }
        }
        if (instanceIds.isEmpty()) {
            return responses;
        }

        Map<UUID, List<StepExecution>> executionsByInstance = executionRepository
                .findByInstanceIdIn(instanceIds)
                .stream()
                .collect(Collectors.groupingBy(execution -> execution.getInstance().getId()));
        Map<UUID, FlowTemplate> templates = templateRepository
                .findAllById(instances.stream()
                        .filter(Objects::nonNull)
                        .map(FlowInstance::getTemplateId)
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList())
                .stream()
                .collect(Collectors.toMap(FlowTemplate::getId, t -> t));
        List<UUID> orderIds = instances.stream()
                        .filter(Objects::nonNull)
                        .map(FlowInstance::getOrderId)
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList();
        Map<UUID, ProstheticsOrder> orders = orderRepository
                .findWithPatientByIds(orderIds)
                .stream()
                .collect(Collectors.toMap(ProstheticsOrder::getId, o -> o));
        Map<String, String> pibByPatientId = patientView
                ? resolvePatientPibs(orders.values())
                : Map.of();

        for (int index = 0; index < instances.size(); index++) {
            FlowInstance instance = instances.get(index);
            FlowInstanceResponse response = responses.get(index);
            if (instance == null || response == null) {
                continue;
            }
            List<StepExecution> executions = executionsByInstance
                    .getOrDefault(instance.getId(), List.of());
            UUID stepId = instance.getCurrentStepId();
            if (stepId != null) {
                executions.stream()
                        .filter(e -> stepId.equals(e.getStepId())
                                && e.getStatus() == StepExecutionStatus.IN_PROGRESS)
                        .findFirst()
                        .ifPresent(e -> response.setCurrentExecutionId(e.getId()));
            }
            FlowTemplate template = templates.get(instance.getTemplateId());
            if (template != null) {
                response.setTemplateName(template.getName());
            }
            ProstheticsOrder order = orders.get(instance.getOrderId());
            if (order != null) {
                response.setOrderNumber(order.getOrderNumber());
                response.setMisOrderNumber(order.getMisOrderNumber());
                if (patientView) {
                    response.setPatientPib(resolvePatientPib(order, pibByPatientId));
                }
            }
            Map<UUID, String> priorValues = new LinkedHashMap<>();
            for (StepExecution e : executions) {
                if (e.getStatus() == StepExecutionStatus.COMPLETED && StringUtils.hasText(e.getValues())) {
                    priorValues.put(e.getStepId(), e.getValues());
                }
            }
            if (!priorValues.isEmpty()) {
                response.setPriorStepValues(priorValues);
            }
            if (stepId != null && StringUtils.hasText(instance.getTemplateSnapshot())) {
                try {
                    SnapshotTemplate snapshot = snapshotParser.parse(instance.getTemplateSnapshot());
                    SnapshotStage currentStage = findStage(snapshot, instance.getCurrentStageId());
                    response.setCurrentStageName(currentStage.getName());
                    response.setCurrentStepName(findStep(currentStage, stepId).getName());
                } catch (BadRequestException ignored) {
                    // stage/step may be absent for NEW / terminal statuses
                }
            }
        }
        return responses;
    }

    /** One MIS roster fetch for every distinct external patient on the page. */
    private Map<String, String> resolvePatientPibs(Collection<ProstheticsOrder> orders) {
        Set<String> ids = orders.stream()
                .map(ProstheticsOrder::getPatient)
                .filter(Objects::nonNull)
                .map(ProstheticsPatient::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Map.of();
        }
        try {
            return patientService.getPibs(ids);
        } catch (Exception e) {
            log.warn("Batched PIB resolution failed for {} patients: {}", ids.size(), e.getMessage());
            return Map.of();
        }
    }

    // readOnly: pure read, no audit emit (the view fires at the controller
    // boundary — a readOnly tx would silently drop an in-method emit, #391).
    @Transactional(readOnly = true)
    public FlowInstanceResponse get(UUID instanceId, Long userId, boolean allowAll) {
        FlowInstance instance = requireOwner(instanceId, userId, allowAll);
        // No audit emit here: the instance view fires once per opening at the
        // controller boundary (FlowInstanceController.get).
        return toResponse(instance);
    }

    // readOnly: pure read, no audit emit (see get() above, #391).
    @Transactional(readOnly = true)
    public Map<String, Object> getSnapshot(UUID instanceId, Long userId, boolean allowAll) {
        String json = requireOwner(instanceId, userId, allowAll).getTemplateSnapshot();
        // No audit emit here: the snapshot view fires once per opening at the
        // controller boundary (FlowInstanceController.getSnapshot).
        if (!StringUtils.hasText(json)) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (JacksonException e) {
            throw new BadRequestException("Snapshot could not be parsed");
        }
    }

    @Transactional(readOnly = true)
    public FailureSnapshotResponse getFailureSnapshot(UUID instanceId, Long userId, boolean allowAll) {
        requireOwner(instanceId, userId, allowAll);
        return failureSnapshotService.getByInstance(instanceId);
    }

    @Transactional(readOnly = true)
    public List<ResourceUsageResponse> listResources(UUID instanceId, Long userId, boolean allowAll) {
        requireOwner(instanceId, userId, allowAll);
        SnapshotTemplate snapshot = snapshotParser.parse(instanceRepository.findById(instanceId)
                .orElseThrow(() -> new NotFoundException("Instance not found: " + instanceId))
                .getTemplateSnapshot());
        return resourceUsageRepository.findByInstanceId(instanceId).stream()
                .sorted(Comparator.comparing(ResourceUsage::getCreatedAt,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .map(u -> toResourceResponse(u, snapshot))
                .toList();
    }

    @Transactional
    public byte[] generateReport(UUID instanceId, Long userId, boolean allowAll) {
        FlowInstance instance = requireOwner(instanceId, userId, allowAll);
        ProstheticsOrder order = orderRepository.findById(instance.getOrderId())
                .orElseThrow(() -> new NotFoundException("Order not found: " + instance.getOrderId()));
        SnapshotTemplate snapshot = snapshotParser.parse(instance.getTemplateSnapshot());
        List<StepExecution> executions = executionRepository.findByInstanceId(instanceId);
        List<ResourceUsage> resources = resourceUsageRepository.findByInstanceId(instanceId);
        final byte[] report;
        if (instance.getStatus() == FlowInstanceStatus.FAILED) {
            String category = failureSnapshotService.getByInstance(instanceId).getCategory();
            String description = instance.getFailReason();
            report = pdfService.generateFailureReport(instance, order, snapshot, category, description);
        } else {
            report = pdfService.generateFinalReport(instance, order, snapshot, executions, resources);
        }
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("prosthetics")
                .functionalArea("report")
                .action("prosthetics.report.generate")
                .actionType(ActionType.GENERATE)
                .target(new AuditEvent.AuditTarget("FlowInstance", instanceId.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditChanges.fieldChanged("reportContent", DataClass.RESTRICTED)))
                .source(AuditEvent.AuditSource.API)
                .build());
        return report;
    }

    @Transactional("prosthTransactionManager")
    public void recordReportFailure(UUID id) {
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
    }

    @Transactional("prosthTransactionManager")
    public void recordReportDownload(UUID id) {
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
    }

    @Transactional
    public FlowInstanceResponse fail(UUID instanceId, String category, String description, String snapshotJson,
                                     Long userId) {
        FlowInstance instance = lockOwned(instanceId, userId);
        if (category == null || !ALLOWED_FAIL_CATEGORIES.contains(category.toLowerCase())) {
            throw new BadRequestException("Недопустима категорія провалу");
        }
        if (instance.getStatus() != FlowInstanceStatus.IN_PROGRESS) {
            throw new BadRequestException("Instance cannot be failed from its current status");
        }
        instance.setStatus(FlowInstanceStatus.FAILED);
        instance.setFailReason(description);
        instance.setEndTime(LocalDateTime.now());
        instanceRepository.save(instance);
        com.superhumans.prosthesismanufacturing.entity.FailureSnapshot snapshot =
                failureSnapshotService.create(instance, category, description, snapshotJson, userId);
        auditService.logAction("FlowInstance", instance.getId(), "FAIL", userId);
        // The legacy FailureSnapshot CREATE row has no v2 twin (#398 item 4):
        // link the snapshot as a related entity so
        // GET /api/audit/entities/FailureSnapshot/{id} keeps working
        // post-flip (null-tolerant like the legacy row itself).
        final List<AuditEvent.AuditTarget> relatedSnapshot = snapshot == null
                || snapshot.getId() == null
                ? List.of()
                : List.of(new AuditEvent.AuditTarget(
                        "FailureSnapshot", snapshot.getId().toString(), null));
        auditEmitter.emit("prosthetics", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("prosthetics")
                .functionalArea("instance")
                .action("prosthetics.instance.fail")
                .actionType(ActionType.FAIL)
                .target(new AuditEvent.AuditTarget("FlowInstance", instanceId.toString(), null))
                .relatedEntities(relatedSnapshot)
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(
                        AuditChanges.statusChanged("IN_PROGRESS", "FAILED"),
                        AuditChanges.fieldChanged("failReason", DataClass.NARRATIVE)))
                .source(AuditEvent.AuditSource.API)
                .build());
        return toResponse(instance);
    }

    void advance(FlowInstance instance, SnapshotTemplate snapshot, SnapshotStage stage, SnapshotStep step,
                 LocalDateTime now, Long userId) {
        int stepIdx = stepIndex(stage).applyAsInt(step);
        if (stepIdx + 1 < stage.getSteps().size()) {
            SnapshotStep next = stage.getSteps().get(stepIdx + 1);
            instance.setCurrentStepId(next.getId());
            instanceRepository.save(instance);
            createExecution(instance, stage.getId(), next.getId(),
                    nextAttemptNumber(instance, next.getId()), now);
            return;
        }
        moveToNextStage(instance, snapshot, stage, now, userId);
    }

    void moveToNextStage(FlowInstance instance, SnapshotTemplate snapshot, SnapshotStage currentStage,
                         LocalDateTime now, Long userId) {
        int stageIdx = stageIndex(snapshot).applyAsInt(currentStage);
        if (stageIdx + 1 < snapshot.getStages().size()) {
            SnapshotStage nextStage = snapshot.getStages().get(stageIdx + 1);
            SnapshotStep firstStep = nextStage.getSteps().stream()
                    .min(Comparator.comparingInt(stepIndex(nextStage)))
                    .orElseThrow(() -> new BadRequestException(
                            "Stage " + nextStage.getName() + " has no steps"));
            instance.setStatus(FlowInstanceStatus.IN_PROGRESS);
            instance.setCurrentStageId(nextStage.getId());
            instance.setCurrentStepId(firstStep.getId());
            instanceRepository.save(instance);
            createExecution(instance, nextStage.getId(), firstStep.getId(),
                    nextAttemptNumber(instance, firstStep.getId()), now);
        } else {
            instance.setStatus(FlowInstanceStatus.COMPLETED);
            instance.setCurrentStageId(null);
            instance.setCurrentStepId(null);
            instance.setEndTime(now);
            instanceRepository.save(instance);
        }
    }

    private int nextAttemptNumber(FlowInstance instance, UUID stepId) {
        return executionRepository.findByInstanceIdAndStepId(instance.getId(), stepId).stream()
                .map(StepExecution::getAttemptNumber)
                .filter(Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(0) + 1;
    }

    void createExecution(FlowInstance instance, UUID stageId, UUID stepId, int attemptNumber, LocalDateTime now) {
        StepExecution execution = StepExecution.builder()
                .instance(instance)
                .stageId(stageId)
                .stepId(stepId)
                .attemptNumber(attemptNumber)
                .status(StepExecutionStatus.IN_PROGRESS)
                .startedAt(now)
                .activeSeconds(0L)
                .build();
        executionRepository.save(execution);
    }

    private void saveResources(FlowInstance instance, StepExecution execution,
                               List<ResourceUsageRequest> requests, Long userId) {
        if (requests == null) {
            return;
        }
        for (ResourceUsageRequest request : requests) {
            if (request.getMaterial() == null || request.getMaterial().isBlank()) {
                throw new BadRequestException("Resource material is required");
            }
            ResourceUsage usage = ResourceUsage.builder()
                    .instance(instance)
                    .stepExecution(execution)
                    .material(request.getMaterial())
                    .qty(request.getQuantity() == null ? BigDecimal.ZERO : request.getQuantity())
                    .unit(request.getUnit())
                    .minutes(request.getMinutes())
                    .recordedBy(userId)
                    .build();
            resourceUsageRepository.save(usage);
        }
    }

    void validateValues(String valuesJson, SnapshotStep step) {
        validateValues(valuesJson, step, false);
    }

    void validateValues(String valuesJson, SnapshotStep step, boolean strictUl02) {
        Map<String, Object> values = parseValues(valuesJson);
        // Soft-liner exclusive rule: exactly one of the two variants must hold (Phase 3)
        if (SOFT_LINER_STEP_ID.equals(step.getId())) {
            boolean visual = Boolean.TRUE.equals(values.get(VISUAL_SOFT_LINER_KEY));
            boolean tactile = Boolean.TRUE.equals(values.get(TACTILE_SOFT_LINER_KEY));
            boolean notRequired = Boolean.TRUE.equals(values.get(NOT_REQUIRED_SOFT_LINER_KEY));
            boolean allowed = (visual && tactile && !notRequired) || (notRequired && !visual && !tactile);
            if (!allowed) {
                throw new BadRequestException(
                        "Для переходу виберіть або обидва контрольні чекбокси "
                                + "«Візуальний контроль чистоти помʼякшуючого вкладиша» та "
                                + "«Тактильний контроль поверхні…», або чекбокс "
                                + "«Помʼякшуючий вкладиш не потрібен» — інші комбінації не дозволені");
            }
            return;
        }
        if ("MEASUREMENT".equals(step.getStepType())) {
            // Both upper-limb routes share the same frontend-key contract
            // (issue #488). UL-02 is also detected by the snapshot flag for
            // historic/unknown measurement steps of that tree; UL-01 is
            // detected explicitly because its snapshot flag is false.
            boolean upperLimbMeasurement = strictUl02
                    || UPPER_LIMB_MEASUREMENT_STEP_ID.equals(step.getId())
                    || LEGACY_UPPER_LIMB_MEASUREMENT_STEP_ID.equals(step.getId());
            if (upperLimbMeasurement) {
                validateUpperLimbSide(values);
                validateUpperLimbBilateral(values);
                validateUpperLimbExtraMeasurements(values);
                long filled = countUpperLimbMeasurementValues(values,
                        UPPER_LIMB_MEASUREMENT_STEP_ID.equals(step.getId()));
                if (filled < MIN_MEASUREMENT_VALUES) {
                    throw new BadRequestException(
                            "Заповніть щонайменше " + MIN_MEASUREMENT_VALUES
                                    + " значення вимірювань для переходу до наступного кроку");
                }
            } else {
                // Legacy MEASUREMENT branch (LL-02 / other measurement templates).
                // The measurement step collects values via the visual measurement
                // forms: the transition rule is "at least MIN_MEASUREMENT_VALUES
                // filled values" (any form field). Required CHECKBOX elements
                // (e.g. the ЗІЗ acknowledgment merged from the documentation step)
                // gate separately and do NOT count towards the fill threshold.
                Set<String> checkboxKeys = step.getElements().stream()
                        .filter(element -> "CHECKBOX".equals(element.getElementType()))
                        .map(element -> element.getId().toString())
                        .collect(Collectors.toSet());
                long filled = values.entrySet().stream()
                        .filter(entry -> !checkboxKeys.contains(entry.getKey()))
                        .filter(entry -> entry.getValue() != null
                                && !String.valueOf(entry.getValue()).isBlank())
                        .count();
                if (!LOWER_LIMB_MEASUREMENT_STEP_ID.equals(step.getId())
                        && filled < MIN_MEASUREMENT_VALUES) {
                    throw new BadRequestException(
                            "Заповніть щонайменше " + MIN_MEASUREMENT_VALUES
                                    + " значення вимірювань для переходу до наступного кроку");
                }
            }
            for (SnapshotElement element : step.getElements()) {
                if ("CHECKBOX".equals(element.getElementType()) && element.isRequired()
                        && !Boolean.TRUE.equals(values.get(element.getId().toString()))) {
                    throw new BadRequestException("Поле «" + element.getLabel() + "» обов'язкове");
                }
            }
            // The ЗІЗ confirmation on the «Зняття мірок» step is a hardcoded
            // wizard field (not a DB element): the step cannot advance without it.
            // This hardcoded gate applies only to the legacy UL-01 measurement
            // step (e0000002) — UL-02 has no PPE checkbox gate.
            if (LEGACY_UPPER_LIMB_MEASUREMENT_STEP_ID.equals(step.getId())
                    && !Boolean.TRUE.equals(values.get("ppe-measurement-non-sterile-gloves"))) {
                throw new BadRequestException(
                        "Поле «Нестерильні оглядові нітрилові рукавички» обов'язкове");
            }
            return;
        }
        for (SnapshotElement element : step.getElements()) {
            Object value = values.get(element.getId().toString());
            if (element.isRequired()) {
                // UL-02 (issue #463): a required CHECKBOX must be exactly boolean
                // true — the string "true" must not pass. Legacy snapshots keep
                // the isBlank semantics.
                if (strictUl02 && "CHECKBOX".equals(element.getElementType())
                        && !Boolean.TRUE.equals(value)) {
                    throw new BadRequestException(
                            "Поле «" + element.getLabel() + "» обов'язкове");
                }
                if (!strictUl02 || !"CHECKBOX".equals(element.getElementType())) {
                    if (isBlank(value)) {
                        throw new BadRequestException(
                                "Поле «" + element.getLabel() + "» обов'язкове");
                    }
                }
            }
            if (value == null) {
                continue;
            }
            if (element.getElementType() != null && element.getElementType().startsWith("TEXT")) {
                String text = String.valueOf(value);
                if (element.getRegexPattern() != null && !text.matches(element.getRegexPattern())) {
                    throw new BadRequestException(
                            "Поле «" + element.getLabel() + "» не відповідає формату");
                }
            }
            if ("NUMERIC_INPUT".equals(element.getElementType())) {
                BigDecimal numeric = toBigDecimal(value);
                if (numeric == null) {
                    throw new BadRequestException("Поле «" + element.getLabel() + "» має бути числом");
                }
                if (element.getMinValue() != null && numeric.compareTo(element.getMinValue()) < 0) {
                    throw new BadRequestException(
                            "Поле «" + element.getLabel() + "» має бути не менше " + element.getMinValue());
                }
                if (element.getMaxValue() != null && numeric.compareTo(element.getMaxValue()) > 0) {
                    throw new BadRequestException(
                            "Поле «" + element.getLabel() + "» має бути не більше " + element.getMaxValue());
                }
            }
            if (("DROPDOWN".equals(element.getElementType()) || "RADIO".equals(element.getElementType()))
                    && element.getOptions() != null && !element.getOptions().isEmpty()) {
                String option = String.valueOf(value);
                if (!element.getOptions().contains(option)) {
                    throw new BadRequestException(
                            "Поле «" + element.getLabel() + "» має недопустиме значення");
                }
            }
            if (element.getMinCount() != null || element.getMaxCount() != null) {
                int count = countValues(value);
                if (element.getMinCount() != null && count < element.getMinCount()) {
                    throw new BadRequestException(
                            "Поле «" + element.getLabel() + "» вимагає щонайменше "
                                    + element.getMinCount() + " значень");
                }
                if (element.getMaxCount() != null && count > element.getMaxCount()) {
                    throw new BadRequestException(
                            "Поле «" + element.getLabel() + "» допускає не більше "
                                    + element.getMaxCount() + " значень");
                }
            }
        }
    }

    /**
     * Counts only the diagram keys for this step. The amputation
     * side and the four additional millimetre fields are validated separately
     * and never contribute to the «at least three measurements» rule.
     */
    private long countUpperLimbMeasurementValues(Map<String, Object> values, boolean independentStump) {
        long filled = 0;
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            if (!UPPER_LIMB_MEASUREMENT_KEYS.contains(entry.getKey())
                    && !(independentStump && UL02_STUMP_KEYS.contains(entry.getKey()))) {
                continue;
            }
            Object value = entry.getValue();
            if (value == null) {
                continue;
            }
            if (value instanceof Boolean) {
                throw new BadRequestException("Значення вимірювань мають бути числовими");
            }
            String text = String.valueOf(value).trim();
            if (text.isBlank()) {
                continue;
            }
            requireMeasurementDecimal(text);
            filled++;
        }
        return filled;
    }

    /**
     * The side is optional and stored as a single code. BILATERAL is supported
     * here for legacy records even though the order/template {@code LimbSide}
     * enum only has LEFT/RIGHT (issue #488). New input stores R/L only and
     * reports «Білатеральний» as a separate boolean flag.
     */
    private void validateUpperLimbSide(Map<String, Object> values) {
        Object value = values.get(UPPER_LIMB_SIDE_KEY);
        if (value == null) {
            return;
        }
        if (value instanceof Boolean) {
            throw invalidUpperLimbSide();
        }
        String side = String.valueOf(value).trim();
        if (side.isBlank()) {
            return;
        }
        if (!UPPER_LIMB_SIDES.contains(side)) {
            throw invalidUpperLimbSide();
        }
    }

    /** The bilateral flag is optional; when present it must be a boolean. */
    private void validateUpperLimbBilateral(Map<String, Object> values) {
        Object value = values.get(UPPER_LIMB_BILATERAL_KEY);
        if (value == null) {
            return;
        }
        if (!(value instanceof Boolean)) {
            throw new BadRequestException("Ознака «Білатеральний» має бути так/ні");
        }
    }

    /**
     * The four additional millimetre fields are optional, but a supplied value
     * must be numeric. Values are kept verbatim — no cm↔mm conversion.
     */
    private void validateUpperLimbExtraMeasurements(Map<String, Object> values) {
        for (String key : UPPER_LIMB_EXTRA_MEASUREMENT_KEYS) {
            Object value = values.get(key);
            if (value == null) {
                continue;
            }
            if (value instanceof Boolean) {
                throw new BadRequestException("Значення вимірювань мають бути числовими");
            }
            String text = String.valueOf(value).trim();
            if (text.isBlank()) {
                continue;
            }
            requireMeasurementDecimal(text);
        }
    }

    private void requireMeasurementDecimal(String text) {
        try {
            new BigDecimal(text.replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new BadRequestException("Значення вимірювань мають бути числовими");
        }
    }

    private BadRequestException invalidUpperLimbSide() {
        return new BadRequestException(
                "Некоректне значення сторони ампутації: дозволено R, L або BILATERAL");
    }

    private boolean isUpperLimbSnapshot(SnapshotTemplate snapshot) {
        if (snapshot == null || snapshot.getStages() == null) {
            return false;
        }
        for (SnapshotStage stage : snapshot.getStages()) {
            if (stage == null || stage.getSteps() == null) {
                continue;
            }
            for (SnapshotStep step : stage.getSteps()) {
                if (step != null && UPPER_LIMB_MEASUREMENT_STEP_ID.equals(step.getId())) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isBlank(Object value) {
        if (value == null) {
            return true;
        }
        if (value instanceof String s) {
            return s.isBlank();
        }
        if (value instanceof Boolean b) {
            return !b;
        }
        if (value instanceof List<?> list) {
            return list.isEmpty();
        }
        return false;
    }

    private int countValues(Object value) {
        if (value instanceof List<?> list) {
            return list.size();
        }
        return 1;
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value instanceof BigDecimal bd) {
            return bd;
        }
        if (value instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Map<String, Object> parseValues(String valuesJson) {
        if (!StringUtils.hasText(valuesJson)) {
            return new LinkedHashMap<>();
        }
        try {
            return objectMapper.readValue(valuesJson, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (JacksonException e) {
            throw new BadRequestException("Step values are not valid JSON");
        }
    }

    private long secondsSince(LocalDateTime startedAt, LocalDateTime resumedAt, LocalDateTime now) {
        LocalDateTime since = resumedAt != null && resumedAt.isAfter(startedAt) ? resumedAt : startedAt;
        return Math.max(0L, Duration.between(since, now).getSeconds());
    }

    private ResourceUsageResponse toResourceResponse(ResourceUsage usage, SnapshotTemplate snapshot) {
        StepExecution execution = usage.getStepExecution();
        UUID stepId = execution == null ? null : execution.getStepId();
        return ResourceUsageResponse.builder()
                .id(usage.getId())
                .stepExecutionId(execution == null ? null : execution.getId())
                .stepId(stepId)
                .stepName(stepId != null ? findStepName(snapshot, stepId) : null)
                .material(usage.getMaterial())
                .qty(usage.getQty())
                .unit(usage.getUnit())
                .minutes(usage.getMinutes())
                .recordedBy(usage.getRecordedBy())
                .createdAt(usage.getCreatedAt())
                .build();
    }

    private String findStepName(SnapshotTemplate snapshot, UUID stepId) {
        for (SnapshotStage stage : snapshot.getStages()) {
            for (SnapshotStep step : stage.getSteps()) {
                if (step.getId().equals(stepId)) {
                    return step.getName();
                }
            }
        }
        return null;
    }

    FlowInstance requireOwner(UUID instanceId, Long userId) {
        FlowInstance instance = instanceRepository.findById(instanceId)
                .orElseThrow(() -> new NotFoundException("Instance not found: " + instanceId));
        return requireOwner(instance, userId);
    }

    /**
     * Shared write rule (decision 2026-12-01): every mutation of an instance or
     * one of its child rows locks the instance first and rechecks the current
     * owner. This closes the window where a stale tab of the previous owner
     * keeps writing after a delegation has been accepted.
     */
    FlowInstance lockOwned(UUID instanceId, Long userId) {
        FlowInstance instance = instanceRepository.findByIdForUpdate(instanceId)
                .orElseThrow(() -> new NotFoundException("Instance not found: " + instanceId));
        return requireOwner(instance, userId);
    }

    /** Public entry point for collaborators that mutate instance children. */
    public FlowInstance lockOwnedInstance(UUID instanceId, Long userId) {
        return lockOwned(instanceId, userId);
    }

    /** Ownership check on an already-loaded instance (for pessimistically fetched rows). */
    FlowInstance requireOwner(FlowInstance instance, Long userId) {
        if (java.util.Objects.equals(instance.getAssignedUserId(), userId)) {
            return instance;
        }
        throw new NotFoundException("Instance not found: " + instance.getId());
    }

    FlowInstance requireOwner(UUID instanceId, Long userId, boolean allowAll) {
        FlowInstance instance = instanceRepository.findById(instanceId)
                .orElseThrow(() -> new NotFoundException("Instance not found: " + instanceId));
        if (allowAll || java.util.Objects.equals(instance.getAssignedUserId(), userId)) {
            return instance;
        }
        throw new NotFoundException("Instance not found: " + instanceId);
    }

    SnapshotStage findStage(SnapshotTemplate snapshot, UUID stageId) {
        return snapshot.getStages().stream()
                .filter(s -> s.getId().equals(stageId))
                .findFirst()
                .orElseThrow(() -> new BadRequestException("Stage is missing from the template snapshot"));
    }
    private SnapshotStep findStep(SnapshotStage stage, UUID stepId) {
        return stage.getSteps().stream()
                .filter(s -> s.getId().equals(stepId))
                .findFirst()
                .orElseThrow(() -> new BadRequestException("Step is missing from the template snapshot"));
    }

    private java.util.function.ToIntFunction<SnapshotStage> stageIndex(SnapshotTemplate snapshot) {
        return stage -> {
            for (int i = 0; i < snapshot.getStages().size(); i++) {
                if (snapshot.getStages().get(i).getId().equals(stage.getId())) {
                    return i;
                }
            }
            return Integer.MAX_VALUE;
        };
    }

    private java.util.function.ToIntFunction<SnapshotStep> stepIndex(SnapshotStage stage) {
        return step -> {
            for (int i = 0; i < stage.getSteps().size(); i++) {
                if (stage.getSteps().get(i).getId().equals(step.getId())) {
                    return i;
                }
            }
            return Integer.MAX_VALUE;
        };
    }

    /**
     * PIB from a batched roster fetch, falling back to the locally stored value
     * when MIS has no entry.
     */
    private String resolvePatientPib(ProstheticsOrder order, Map<String, String> pibByPatientId) {
        if (order.getPatient() == null) {
            return null;
        }
        String localPib = order.getPatient().getPib();
        String resolved = pibByPatientId.get(order.getPatient().getId());
        return resolved == null ? localPib : resolved;
    }
}
