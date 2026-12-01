package com.superhumans.prosthesismanufacturing.service;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.DataClass;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.AuditEventFactory;
import com.superhumans.audit.AuditEventSerializer;
import com.superhumans.audit.AuditEventWriter;
import com.superhumans.audit.AuditOutboxStore;
import com.superhumans.entity.core.AuditEventEntity;
import com.superhumans.entity.core.User;
import com.superhumans.entity.core.UserRole;
import com.superhumans.exception.BadRequestException;
import com.superhumans.exception.BusinessException;
import com.superhumans.exception.NotFoundException;
import com.superhumans.exception.VersionConflictException;
import com.superhumans.prosthesismanufacturing.dto.DelegationItemRequest;
import com.superhumans.prosthesismanufacturing.dto.DelegationOfferRequest;
import com.superhumans.prosthesismanufacturing.dto.DelegationPageResponse;
import com.superhumans.prosthesismanufacturing.dto.DelegationRecipientResponse;
import com.superhumans.prosthesismanufacturing.dto.DelegationResponse;
import com.superhumans.prosthesismanufacturing.dto.DelegationTransferPageResponse;
import com.superhumans.prosthesismanufacturing.dto.DelegationTransferResponse;
import com.superhumans.prosthesismanufacturing.dto.EligibleInstanceResponse;
import com.superhumans.prosthesismanufacturing.dto.PageResponse;
import com.superhumans.prosthesismanufacturing.entity.DelegationItem;
import com.superhumans.prosthesismanufacturing.entity.DelegationRequest;
import com.superhumans.prosthesismanufacturing.entity.DelegationRequestStatus;
import com.superhumans.prosthesismanufacturing.entity.FlowInstance;
import com.superhumans.prosthesismanufacturing.entity.FlowInstanceStatus;
import com.superhumans.prosthesismanufacturing.entity.FlowTemplate;
import com.superhumans.prosthesismanufacturing.repository.DelegationItemRepository;
import com.superhumans.prosthesismanufacturing.repository.DelegationRequestRepository;
import com.superhumans.prosthesismanufacturing.repository.FlowInstanceRepository;
import com.superhumans.prosthesismanufacturing.repository.FlowTemplateRepository;
import com.superhumans.prosthesismanufacturing.service.TemplateSnapshotParser.SnapshotStage;
import com.superhumans.prosthesismanufacturing.service.TemplateSnapshotParser.SnapshotStep;
import com.superhumans.prosthesismanufacturing.service.TemplateSnapshotParser.SnapshotTemplate;
import com.superhumans.repository.core.AuditEventRepository;
import com.superhumans.repository.core.UserRepository;
import com.superhumans.service.PermissionService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Delegation lifecycle (decisions 2026-12-01).
 *
 * <p>An offer never changes the current assignee. Only {@link #accept} mutates
 * ownership, atomically for the whole batch, and only after revalidating both
 * participants and every instance. History is the canonical audit trail; the
 * request rows exist for consent, idempotency and the pending state.
 */
@Service
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class DelegationService {

    static final Set<FlowInstanceStatus> TRANSFERABLE = Set.of(
            FlowInstanceStatus.NEW, FlowInstanceStatus.IN_PROGRESS, FlowInstanceStatus.PAUSED);
    static final Duration REQUEST_TTL = Duration.ofHours(72);
    static final int MAX_BATCH = 20;
    static final int MAX_PAGE_SIZE = 100;
    static final Set<String> TRANSFER_ACTIONS =
            Set.of("prosthetics.delegation.accept");

    DelegationRequestRepository requestRepository;
    DelegationItemRepository itemRepository;
    FlowInstanceRepository instanceRepository;
    FlowTemplateRepository templateRepository;
    UserRepository userRepository;
    PermissionService permissionService;
    TemplateSnapshotParser snapshotParser;
    AuditEventFactory auditEventFactory;
    AuditEventRepository auditEventRepository;
    AuditEventSerializer auditEventSerializer;
    AuditEventWriter auditWriter;
    AuditOutboxStore auditOutbox;

    public DelegationService(
            DelegationRequestRepository requestRepository,
            DelegationItemRepository itemRepository,
            FlowInstanceRepository instanceRepository,
            FlowTemplateRepository templateRepository,
            UserRepository userRepository,
            PermissionService permissionService,
            TemplateSnapshotParser snapshotParser,
            AuditEventFactory auditEventFactory,
            AuditEventRepository auditEventRepository,
            AuditEventSerializer auditEventSerializer,
            @Qualifier("prostheticsAuditEventWriter") AuditEventWriter auditWriter,
            @Qualifier("prostheticsAuditOutboxStore") AuditOutboxStore auditOutbox) {
        this.requestRepository = requestRepository;
        this.itemRepository = itemRepository;
        this.instanceRepository = instanceRepository;
        this.templateRepository = templateRepository;
        this.userRepository = userRepository;
        this.permissionService = permissionService;
        this.snapshotParser = snapshotParser;
        this.auditEventFactory = auditEventFactory;
        this.auditEventRepository = auditEventRepository;
        this.auditEventSerializer = auditEventSerializer;
        this.auditWriter = auditWriter;
        this.auditOutbox = auditOutbox;
    }

    @Transactional
    public DelegationResponse offer(DelegationOfferRequest command, Long actorId) {
        User actor = requireActiveUser(actorId);
        boolean force = Boolean.TRUE.equals(command.force());
        requirePermission(force ? "PROSTHETICS_INSTANCE_FORCE_DELEGATE"
                : "PROSTHETICS_INSTANCE_DELEGATE");
        validateBatch(command);
        String reason = normalizeReason(command.reason(), force);
        User recipient = requireActiveUser(command.recipientUserId());
        if (Objects.equals(recipient.getId(), actorId)) {
            throw new BusinessException("DELEGATION_SELF", "Не можна передати процес самому собі");
        }
        if (!isRecipientEligible(recipient)) {
            throw new BusinessException("DELEGATION_RECIPIENT",
                    "Отримувач не має права приймати процеси або доступу до модуля");
        }
        String fingerprint = fingerprint(command, reason, force);
        requestRepository.lockRequestKey(actorId + ":" + command.requestKey());
        var existing = requestRepository.findByInitiatorUserIdAndRequestKey(actorId, command.requestKey());
        if (existing.isPresent()) {
            if (!existing.get().getFingerprint().equals(fingerprint)) {
                throw new VersionConflictException("Інший склад заявки з тим самим ключем");
            }
            return toResponse(existing.get());
        }

        List<FlowInstance> instances = new ArrayList<>();
        for (DelegationItemRequest item : command.items()) {
            instances.add(requireTransferable(item, actorId, force, recipient.getId()));
        }

        DelegationRequest request = DelegationRequest.builder()
                .initiatorUserId(actorId)
                .recipientUserId(recipient.getId())
                .status(DelegationRequestStatus.PENDING)
                .force(force)
                .reasonText(reason)
                .requestKey(command.requestKey())
                .fingerprint(fingerprint)
                .expiresAt(Instant.now().plus(REQUEST_TTL))
                .build();
        request.setCreatedBy(actorId);
        request.setUpdatedBy(actorId);
        requestRepository.saveAndFlush(request);

        List<DelegationItem> items = new ArrayList<>();
        for (FlowInstance instance : instances) {
            DelegationItem item = DelegationItem.builder()
                    .request(request)
                    .instanceId(instance.getId())
                    .fromUserId(instance.getAssignedUserId())
                    .versionAtProposal(instance.getVersion())
                    .pending(true)
                    .build();
            item.setCreatedBy(actorId);
            item.setUpdatedBy(actorId);
            items.add(item);
        }
        try {
            itemRepository.saveAllAndFlush(items);
        } catch (DataIntegrityViolationException conflict) {
            throw new VersionConflictException("Один із процесів уже має активну заявку на передачу");
        }

        emitStrict(offerEvent(request, instances, actor, force));
        return toResponse(request);
    }

    @Transactional(noRollbackFor = {DelegationExpiredException.class, DelegationInvalidException.class})
    public DelegationResponse accept(UUID requestId, Long actorId) {
        User recipient = requireActiveUser(actorId);
        DelegationRequest request = requestRepository.findByIdForUpdate(requestId)
                .orElseThrow(() -> new NotFoundException("Delegation request not found: " + requestId));
        if (request.getStatus() == DelegationRequestStatus.ACCEPTED) {
            requireRequestRecipient(request, actorId);
            return toResponse(request);
        }
        if (request.getStatus() != DelegationRequestStatus.PENDING) {
            throw new BusinessException("DELEGATION_STATE", "Заявка вже не очікує рішення");
        }
        requireRequestRecipient(request, actorId);
        if (Instant.now().isAfter(request.getExpiresAt())) {
            markTerminal(request, DelegationRequestStatus.EXPIRED, actorId);
            emitTerminal(request, actorId);
            throw new DelegationExpiredException("Термін дії заявки минув");
        }
        List<DelegationItem> items = itemRepository.findByRequestIdOrderByInstanceIdAsc(requestId);
        if (items.isEmpty() || !isRecipientEligible(recipient) || !isInitiatorEligible(request)) {
            markTerminal(request, DelegationRequestStatus.INVALID, actorId);
            emitTerminal(request, actorId);
            throw new DelegationInvalidException("Учасники заявки більше не мають потрібних прав");
        }

        List<FlowInstance> instances = new ArrayList<>();
        for (DelegationItem item : items) {
            FlowInstance instance = instanceRepository.findByIdForUpdate(item.getInstanceId()).orElse(null);
            if (instance == null
                    || Boolean.TRUE.equals(instance.getDeleted())
                    || !TRANSFERABLE.contains(instance.getStatus())
                    || !Objects.equals(instance.getAssignedUserId(), item.getFromUserId())) {
                markTerminal(request, DelegationRequestStatus.INVALID, actorId);
                emitTerminal(request, actorId);
                throw new DelegationInvalidException("Один із процесів більше не можна передати");
            }
            instances.add(instance);
        }

        for (int index = 0; index < items.size(); index++) {
            DelegationItem item = items.get(index);
            FlowInstance instance = instances.get(index);
            Long previousOwner = instance.getAssignedUserId();
            instance.setAssignedUserId(actorId);
            instance.setUpdatedBy(actorId);
            instanceRepository.saveAndFlush(instance);

            item.setVersionAtDecision(instance.getVersion());
            item.setPending(false);
            item.setUpdatedBy(actorId);
            itemRepository.save(item);
            emitStrict(acceptEvent(instance, request, previousOwner, recipient));
        }
        request.setStatus(DelegationRequestStatus.ACCEPTED);
        request.setDecidedAt(Instant.now());
        request.setUpdatedBy(actorId);
        requestRepository.save(request);
        return toResponse(request);
    }

    @Transactional
    public DelegationResponse decline(UUID requestId, Long actorId, String reason) {
        User actor = requireActiveUser(actorId);
        DelegationRequest request = requestRepository.findByIdForUpdate(requestId)
                .orElseThrow(() -> new NotFoundException("Delegation request not found: " + requestId));
        requireRequestRecipient(request, actorId);
        if (request.getStatus() == DelegationRequestStatus.DECLINED) {
            return toResponse(request);
        }
        if (request.getStatus() != DelegationRequestStatus.PENDING) {
            throw new BusinessException("DELEGATION_STATE", "Заявка вже не очікує рішення");
        }
        markTerminal(request, DelegationRequestStatus.DECLINED, actorId);
        emitStrict(decisionEvent("prosthetics.delegation.decline", request, actor));
        return toResponse(request);
    }

    /**
     * Materializes {@code EXPIRED} after the 72-hour window so incoming and
     * outgoing lists do not keep presenting a live PENDING request. The whole
     * run is one transaction: a failure leaves every candidate untouched and
     * the next tick retries.
     */
    @Scheduled(fixedDelayString = "${app.prosthetics.delegation.expiry-sweep-ms:60000}")
    @Transactional
    public void expireOverdueRequests() {
        Instant now = Instant.now();
        List<DelegationRequest> candidates = requestRepository
                .findByStatusAndExpiresAtBefore(DelegationRequestStatus.PENDING, now);
        for (DelegationRequest candidate : candidates) {
            DelegationRequest request = requestRepository.findByIdForUpdate(candidate.getId()).orElse(null);
            if (request == null || request.getStatus() != DelegationRequestStatus.PENDING
                    || (request.getExpiresAt() != null && request.getExpiresAt().isAfter(now))) {
                continue;
            }
            markTerminal(request, DelegationRequestStatus.EXPIRED, 0L);
            emitStrict(expiryEvent(request));
        }
    }

    @Transactional
    public DelegationResponse cancel(UUID requestId, Long actorId) {
        User actor = requireActiveUser(actorId);
        DelegationRequest request = requestRepository.findByIdForUpdate(requestId)
                .orElseThrow(() -> new NotFoundException("Delegation request not found: " + requestId));
        boolean adminForce = permissionService.has("PROSTHETICS_INSTANCE_FORCE_DELEGATE");
        if (!adminForce && !Objects.equals(request.getInitiatorUserId(), actorId)) {
            throw new NotFoundException("Delegation request not found: " + requestId);
        }
        if (request.getStatus() == DelegationRequestStatus.CANCELLED) {
            return toResponse(request);
        }
        if (request.getStatus() != DelegationRequestStatus.PENDING) {
            throw new BusinessException("DELEGATION_STATE", "Заявка вже не очікує рішення");
        }
        markTerminal(request, DelegationRequestStatus.CANCELLED, actorId);
        emitStrict(decisionEvent("prosthetics.delegation.cancel", request, actor));
        return toResponse(request);
    }

    @Transactional(readOnly = true)
    public DelegationPageResponse incoming(Long actorId, String status, int page, int size) {
        requirePermission("PROSTHETICS_INSTANCE_RECEIVE");
        Pageable pageable = pageable(page, size);
        DelegationRequestStatus parsed = parseStatus(status);
        Page<DelegationRequest> result = parsed == null
                ? requestRepository.findByRecipientUserId(actorId, pageable)
                : requestRepository.findByRecipientUserIdAndStatus(actorId, parsed, pageable);
        return toPage(result);
    }

    @Transactional(readOnly = true)
    public DelegationPageResponse outgoing(Long actorId, String status, int page, int size) {
        requireAnyPermission("PROSTHETICS_INSTANCE_DELEGATE", "PROSTHETICS_INSTANCE_FORCE_DELEGATE");
        Pageable pageable = pageable(page, size);
        DelegationRequestStatus parsed = parseStatus(status);
        Page<DelegationRequest> result = parsed == null
                ? requestRepository.findByInitiatorUserId(actorId, pageable)
                : requestRepository.findByInitiatorUserIdAndStatus(actorId, parsed, pageable);
        return toPage(result);
    }

    @Transactional(readOnly = true)
    public PageResponse<EligibleInstanceResponse> eligible(
            Long actorId, String scope, int page, int size) {
        boolean all = "all".equalsIgnoreCase(scope);
        if (all) {
            requirePermission("PROSTHETICS_INSTANCE_FORCE_DELEGATE");
        } else {
            requirePermission("PROSTHETICS_INSTANCE_DELEGATE");
        }
        Pageable pageable = pageable(page, size);
        Page<FlowInstance> result = all
                ? instanceRepository.findEligibleAll(TRANSFERABLE, pageable)
                : instanceRepository.findEligibleByOwner(actorId, TRANSFERABLE, pageable);
        Map<UUID, String> templateNames = templateRepository
                .findAllById(result.getContent().stream().map(FlowInstance::getTemplateId).distinct().toList())
                .stream().collect(Collectors.toMap(FlowTemplate::getId, FlowTemplate::getName));
        List<EligibleInstanceResponse> content = result.getContent().stream()
                .map(instance -> {
                    String[] names = stageAndStepNames(instance);
                    return new EligibleInstanceResponse(
                            instance.getId(),
                            instance.getVersion(),
                            instance.getStatus().name(),
                            templateNames.get(instance.getTemplateId()),
                            names[0],
                            names[1]);
                })
                .toList();
        return new PageResponse<>(content, result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public PageResponse<DelegationRecipientResponse> recipients(
            Long actorId, String query, List<UUID> instanceIds, int page, int size) {
        requireAnyPermission("PROSTHETICS_INSTANCE_DELEGATE", "PROSTHETICS_INSTANCE_FORCE_DELEGATE");
        Set<UserRole> roles = Arrays.stream(UserRole.values())
                .filter(role -> permissionService.hasForRole(role, "PROSTHETICS_INSTANCE_RECEIVE")
                        && permissionService.hasForRole(role, "PROSTHETICS_STEP_COMPLETE")
                        && canAccessModule(role))
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(UserRole.class)));
        if (roles.isEmpty()) {
            return new PageResponse<>(List.of(), 0, Math.min(Math.max(size, 1), MAX_PAGE_SIZE), 0, 0);
        }
        Set<Long> excludeIds = new HashSet<>();
        excludeIds.add(actorId);
        excludeIds.add(-1L);
        if (instanceIds != null) {
            for (UUID instanceId : instanceIds) {
                instanceRepository.findById(instanceId)
                        .map(FlowInstance::getAssignedUserId)
                        .filter(Objects::nonNull)
                        .ifPresent(excludeIds::add);
            }
        }
        String normalizedQuery = normalizeQuery(query);
        Page<User> result = userRepository.findActiveByRoles(
                roles, normalizedQuery == null ? "" : normalizedQuery, excludeIds, pageable(page, size));
        List<DelegationRecipientResponse> content = result.getContent().stream()
                .map(user -> new DelegationRecipientResponse(
                        user.getId(), user.getFullName(), user.getRole() == null ? null : user.getRole().name()))
                .toList();
        return new PageResponse<>(content, result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public DelegationTransferPageResponse transfers(
            UUID instanceId, Long actorId, boolean allowAll, int page, int size) {
        FlowInstance instance = instanceRepository.findById(instanceId)
                .orElseThrow(() -> new NotFoundException("Instance not found: " + instanceId));
        if (!allowAll && !Objects.equals(instance.getAssignedUserId(), actorId)) {
            throw new NotFoundException("Instance not found: " + instanceId);
        }
        int pageNumber = Math.max(0, page);
        int pageSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        Pageable pageable = PageRequest.of(pageNumber, pageSize);
        Page<AuditEventEntity> corePage =
                auditEventRepository.findByTargetTypeAndTargetIdAndActionInOrderByOccurredAtDesc(
                        "FlowInstance", instanceId.toString(), TRANSFER_ACTIONS, pageable);
        Map<UUID, DelegationTransferResponse> merged = new LinkedHashMap<>();
        corePage.getContent().forEach(entity -> merged.put(entity.getAuditId(), toTransfer(entity)));
        List<AuditEvent> pending = auditOutbox.findPendingByTarget(
                "FlowInstance", instanceId.toString(), MAX_PAGE_SIZE);
        pending.stream()
                .filter(event -> TRANSFER_ACTIONS.contains(event.action()))
                .forEach(event -> merged.putIfAbsent(event.auditId(), toTransfer(event)));
        List<DelegationTransferResponse> content = merged.values().stream()
                .sorted(Comparator.comparing(DelegationTransferResponse::occurredAt).reversed())
                .limit(pageSize)
                .toList();
        long total = corePage.getTotalElements() + pending.stream()
                .filter(event -> TRANSFER_ACTIONS.contains(event.action()))
                .count();
        int totalPages = pageSize == 0 ? 0 : (int) Math.ceil((double) total / pageSize);
        return new DelegationTransferPageResponse(
                content, pageNumber, pageSize, total, totalPages,
                instance.getOriginalAssignedUserId(), instance.getAssignedUserId());
    }

    private FlowInstance requireTransferable(DelegationItemRequest item, Long actorId,
            boolean force, Long recipientId) {
        FlowInstance instance = instanceRepository.findById(item.instanceId())
                .orElseThrow(() -> new NotFoundException("Instance not found: " + item.instanceId()));
        if (Boolean.TRUE.equals(instance.getDeleted())) {
            throw new NotFoundException("Instance not found: " + item.instanceId());
        }
        if (!TRANSFERABLE.contains(instance.getStatus())) {
            throw new BusinessException("DELEGATION_STATUS",
                    "Процес можна передати лише зі статусів NEW, IN_PROGRESS або PAUSED");
        }
        if (!force && !Objects.equals(instance.getAssignedUserId(), actorId)) {
            throw new NotFoundException("Instance not found: " + item.instanceId());
        }
        if (!Objects.equals(instance.getVersion(), item.expectedVersion())) {
            throw new VersionConflictException("Процес змінився — оновіть список і повторіть");
        }
        if (Objects.equals(instance.getAssignedUserId(), recipientId)) {
            throw new BusinessException("DELEGATION_SELF", "Отримувач уже є відповідальним");
        }
        if (itemRepository.existsByInstanceIdAndPendingTrue(instance.getId())) {
            throw new VersionConflictException("Процес уже має активну заявку на передачу");
        }
        return instance;
    }

    private void validateBatch(DelegationOfferRequest command) {
        if (command == null || command.items() == null) {
            throw new BadRequestException("items must not be empty");
        }
        if (command.items().size() < 1 || command.items().size() > MAX_BATCH) {
            throw new BadRequestException("items must contain 1..20 instances");
        }
        Set<UUID> seen = new HashSet<>();
        for (DelegationItemRequest item : command.items()) {
            if (item == null || item.instanceId() == null || item.expectedVersion() == null
                    || item.expectedVersion() < 0) {
                throw new BadRequestException("Each item needs instanceId and a non-negative expectedVersion");
            }
            if (!seen.add(item.instanceId())) {
                throw new BadRequestException("Duplicate instanceId in the batch");
            }
        }
    }

    private String normalizeReason(String reason, boolean force) {
        String normalized = normalizeOptionalReason(reason);
        if (force && normalized == null) {
            throw new BadRequestException("Для примусової передачі причина обов’язкова");
        }
        return normalized;
    }

    private String normalizeOptionalReason(String reason) {
        if (reason == null) {
            return null;
        }
        String trimmed = reason.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 500) {
            throw new BadRequestException("Причина не повинна перевищувати 500 символів");
        }
        return trimmed;
    }

    private String fingerprint(DelegationOfferRequest command, String reason, boolean force) {
        String canonical = command.items().stream()
                .sorted(Comparator.comparing(item -> item.instanceId().toString()))
                .map(item -> item.instanceId() + ":" + item.expectedVersion())
                .collect(Collectors.joining(","))
                + "|" + command.recipientUserId()
                + "|" + (reason == null ? "" : reason)
                + "|" + force;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private User requireActiveUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("User not found: " + userId));
        if (Boolean.TRUE.equals(user.getDeleted())) {
            throw new SecurityException("User is inactive");
        }
        return user;
    }

    private boolean isRecipientEligible(User user) {
        return user != null
                && !Boolean.TRUE.equals(user.getDeleted())
                && permissionService.hasForRole(user.getRole(), "PROSTHETICS_INSTANCE_RECEIVE")
                && permissionService.hasForRole(user.getRole(), "PROSTHETICS_STEP_COMPLETE")
                && canAccessModule(user.getRole());
    }

    private boolean isInitiatorEligible(DelegationRequest request) {
        User initiator = userRepository.findById(request.getInitiatorUserId()).orElse(null);
        if (initiator == null || Boolean.TRUE.equals(initiator.getDeleted())
                || !canAccessModule(initiator.getRole())) {
            return false;
        }
        String required = request.isForce()
                ? "PROSTHETICS_INSTANCE_FORCE_DELEGATE"
                : "PROSTHETICS_INSTANCE_DELEGATE";
        return permissionService.hasForRole(initiator.getRole(), required);
    }

    private boolean canAccessModule(UserRole role) {
        return permissionService.hasForRole(role, "PROSTHETICS_DASHBOARD")
                || permissionService.hasForRole(role, "MODULE_PROSTHETICS_ACCESS");
    }

    private void requirePermission(String code) {
        if (!permissionService.has(code)) {
            throw new SecurityException("Access denied");
        }
    }

    private void requireAnyPermission(String... codes) {
        if (!permissionService.hasAny(codes)) {
            throw new SecurityException("Access denied");
        }
    }

    private void requireRequestRecipient(DelegationRequest request, Long actorId) {
        if (!Objects.equals(request.getRecipientUserId(), actorId)) {
            throw new NotFoundException("Delegation request not found: " + request.getId());
        }
    }

    private void markTerminal(DelegationRequest request, DelegationRequestStatus status, Long actorId) {
        request.setStatus(status);
        request.setDecidedAt(Instant.now());
        request.setUpdatedBy(actorId);
        requestRepository.save(request);
        List<DelegationItem> items = itemRepository.findByRequestId(request.getId());
        items.forEach(item -> {
            item.setPending(false);
            item.setUpdatedBy(actorId);
        });
        itemRepository.saveAll(items);
    }

    private DelegationRequestStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return DelegationRequestStatus.valueOf(status.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new BadRequestException("Unknown delegation status: " + status);
        }
    }

    private Pageable pageable(int page, int size) {
        return PageRequest.of(Math.max(0, page), Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
    }

    private DelegationPageResponse toPage(Page<DelegationRequest> page) {
        List<UUID> requestIds = page.getContent().stream().map(DelegationRequest::getId).toList();
        Map<UUID, Long> itemCounts = requestIds.isEmpty()
                ? Map.of()
                : itemRepository.findByRequestIdIn(requestIds).stream()
                        .collect(Collectors.groupingBy(
                                item -> item.getRequest().getId(), Collectors.counting()));
        Set<Long> userIds = page.getContent().stream()
                .flatMap(request -> java.util.stream.Stream.of(
                        request.getInitiatorUserId(), request.getRecipientUserId()))
                .collect(Collectors.toSet());
        Map<Long, User> users = loadUsers(userIds);
        List<DelegationResponse> content = page.getContent().stream()
                .map(request -> toResponse(request, users, itemCounts))
                .toList();
        return new DelegationPageResponse(content, page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }

    private DelegationResponse toResponse(DelegationRequest request) {
        Set<Long> userIds = Set.of(request.getInitiatorUserId(), request.getRecipientUserId());
        Map<Long, User> users = loadUsers(userIds);
        Map<UUID, Long> itemCounts = Map.of(request.getId(),
                (long) itemRepository.findByRequestId(request.getId()).size());
        return toResponse(request, users, itemCounts);
    }

    private DelegationResponse toResponse(DelegationRequest request, Map<Long, User> users,
            Map<UUID, Long> itemCounts) {
        User initiator = users.get(request.getInitiatorUserId());
        User recipient = users.get(request.getRecipientUserId());
        return new DelegationResponse(
                request.getId(),
                request.getStatus() == null ? null : request.getStatus().name(),
                request.isForce(),
                request.getInitiatorUserId(),
                initiator == null ? null : initiator.getFullName(),
                request.getRecipientUserId(),
                recipient == null ? null : recipient.getFullName(),
                itemCounts.getOrDefault(request.getId(), 0L).intValue(),
                request.getReasonText(),
                request.getCreatedAt(),
                request.getExpiresAt(),
                request.getDecidedAt());
    }

    private Map<Long, User> loadUsers(Collection<Long> ids) {
        Set<Long> distinct = ids.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (distinct.isEmpty()) {
            return Map.of();
        }
        return userRepository.findAllById(distinct).stream()
                .collect(Collectors.toMap(User::getId, user -> user));
    }

    private String[] stageAndStepNames(FlowInstance instance) {
        if (instance.getCurrentStageId() == null || instance.getCurrentStepId() == null
                || instance.getTemplateSnapshot() == null) {
            return new String[]{null, null};
        }
        try {
            SnapshotTemplate snapshot = snapshotParser.parse(instance.getTemplateSnapshot());
            SnapshotStage stage = snapshot.getStages().stream()
                    .filter(candidate -> candidate.getId().equals(instance.getCurrentStageId()))
                    .findFirst().orElse(null);
            if (stage == null) {
                return new String[]{null, null};
            }
            SnapshotStep step = stage.getSteps().stream()
                    .filter(candidate -> candidate.getId().equals(instance.getCurrentStepId()))
                    .findFirst().orElse(null);
            return new String[]{stage.getName(), step == null ? null : step.getName()};
        } catch (RuntimeException unreadableSnapshot) {
            return new String[]{null, null};
        }
    }

    private String normalizeQuery(String query) {
        if (query == null) {
            return null;
        }
        String trimmed = query.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private AuditEvent offerEvent(DelegationRequest request, List<FlowInstance> instances,
            User actor, boolean force) {
        return AuditEvent.builder()
                .actor(AuditActorResolver.fromUser(actor))
                .eventClass(EventClass.BUSINESS)
                .module("prosthetics")
                .functionalArea("delegation")
                .action(force ? "prosthetics.delegation.force" : "prosthetics.delegation.offer")
                .actionType(force ? ActionType.UPDATE : ActionType.CREATE)
                .target(new AuditEvent.AuditTarget(
                        "DelegationRequest", request.getId().toString(), null))
                .relatedEntities(instances.stream()
                        .map(instance -> new AuditEvent.AuditTarget(
                                "FlowInstance", instance.getId().toString(), null))
                        .toList())
                .metadata(Map.of("delegationRequestId", request.getId().toString()))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.API)
                .build();
    }

    private AuditEvent acceptEvent(FlowInstance instance, DelegationRequest request,
            Long previousOwner, User recipient) {
        return AuditEvent.builder()
                .actor(AuditActorResolver.fromUser(recipient))
                .eventClass(EventClass.BUSINESS)
                .module("prosthetics")
                .functionalArea("delegation")
                .action("prosthetics.delegation.accept")
                .actionType(ActionType.UPDATE)
                .target(new AuditEvent.AuditTarget("FlowInstance", instance.getId().toString(), null))
                .relatedEntities(List.of(new AuditEvent.AuditTarget(
                        "DelegationRequest", request.getId().toString(), null)))
                .metadata(Map.of("delegationRequestId", request.getId().toString()))
                .changes(List.of(new AuditEvent.AuditChange(
                        "assignedUserId", AuditEvent.ChangeType.SET, DataClass.IDENTIFIER,
                        previousOwner, recipient.getId())))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.API)
                .build();
    }

    private AuditEvent decisionEvent(String action, DelegationRequest request, User actor) {
        return AuditEvent.builder()
                .actor(AuditActorResolver.fromUser(actor))
                .eventClass(EventClass.BUSINESS)
                .module("prosthetics")
                .functionalArea("delegation")
                .action(action)
                .actionType("prosthetics.delegation.cancel".equals(action)
                        ? ActionType.CANCEL : ActionType.UPDATE)
                .target(new AuditEvent.AuditTarget(
                        "DelegationRequest", request.getId().toString(), null))
                .metadata(Map.of("delegationRequestId", request.getId().toString()))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.API)
                .build();
    }

    private AuditEvent terminalEvent(DelegationRequest request, User actor) {
        return AuditEvent.builder()
                .actor(AuditActorResolver.fromUser(actor))
                .eventClass(EventClass.BUSINESS)
                .module("prosthetics")
                .functionalArea("delegation")
                .action("prosthetics.delegation.expire")
                .actionType(ActionType.UPDATE)
                .target(new AuditEvent.AuditTarget(
                        "DelegationRequest", request.getId().toString(), null))
                .metadata(Map.of("delegationRequestId", request.getId().toString()))
                .reasonCode(request.getStatus().name())
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.API)
                .build();
    }

    private void emitTerminal(DelegationRequest request, Long actorId) {
        User actor = userRepository.findById(actorId).orElse(null);
        if (actor != null) {
            emitStrict(terminalEvent(request, actor));
        }
    }

    private AuditEvent expiryEvent(DelegationRequest request) {
        return AuditEvent.builder()
                .actor(AuditActorResolver.system("prosthetics-delegation-expiry"))
                .eventClass(EventClass.BUSINESS)
                .module("prosthetics")
                .functionalArea("delegation")
                .action("prosthetics.delegation.expire")
                .actionType(ActionType.UPDATE)
                .target(new AuditEvent.AuditTarget(
                        "DelegationRequest", request.getId().toString(), null))
                .metadata(Map.of("delegationRequestId", request.getId().toString()))
                .reasonCode(DelegationRequestStatus.EXPIRED.name())
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.SCHEDULED_JOB)
                .build();
    }

    private void emitStrict(AuditEvent event) {
        auditWriter.append(auditEventFactory.attachRequestContext(event));
    }

    private DelegationTransferResponse toTransfer(AuditEventEntity entity) {
        return toTransfer(auditEventSerializer.deserialize(entity.getEventPayload()));
    }

    private DelegationTransferResponse toTransfer(AuditEvent event) {
        Long from = null;
        Long to = null;
        for (AuditEvent.AuditChange change : event.changes()) {
            if ("assignedUserId".equals(change.field())) {
                from = parseLong(change.oldValue());
                to = parseLong(change.newValue());
            }
        }
        UUID delegationRequestId = null;
        Object metadataValue = event.metadata().get("delegationRequestId");
        if (metadataValue instanceof String text) {
            try {
                delegationRequestId = UUID.fromString(text);
            } catch (IllegalArgumentException ignored) {
                // Malformed metadata is not a reason to hide the transition.
            }
        }
        return new DelegationTransferResponse(
                event.auditId(),
                event.action(),
                parseLong(event.actor() == null ? null : event.actor().id()),
                event.actor() == null ? null : event.actor().displayName(),
                event.occurredAt(),
                from,
                to,
                delegationRequestId);
    }

    private Long parseLong(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(value.toString());
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }
}