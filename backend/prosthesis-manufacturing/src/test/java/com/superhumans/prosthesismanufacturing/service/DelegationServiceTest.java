package com.superhumans.prosthesismanufacturing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.AuditEventFactory;
import com.superhumans.audit.AuditEventSerializer;
import com.superhumans.audit.AuditEventWriter;
import com.superhumans.audit.AuditOutboxStore;
import com.superhumans.entity.core.User;
import com.superhumans.entity.core.UserRole;
import com.superhumans.exception.BadRequestException;
import com.superhumans.exception.BusinessException;
import com.superhumans.exception.NotFoundException;
import com.superhumans.prosthesismanufacturing.dto.DelegationItemRequest;
import com.superhumans.prosthesismanufacturing.dto.DelegationOfferRequest;
import com.superhumans.prosthesismanufacturing.dto.DelegationResponse;
import com.superhumans.prosthesismanufacturing.entity.DelegationItem;
import com.superhumans.prosthesismanufacturing.entity.DelegationRequest;
import com.superhumans.prosthesismanufacturing.entity.DelegationRequestStatus;
import com.superhumans.prosthesismanufacturing.entity.FlowInstance;
import com.superhumans.prosthesismanufacturing.entity.FlowInstanceStatus;
import com.superhumans.prosthesismanufacturing.repository.DelegationItemRepository;
import com.superhumans.prosthesismanufacturing.repository.DelegationRequestRepository;
import com.superhumans.prosthesismanufacturing.repository.FlowInstanceRepository;
import com.superhumans.prosthesismanufacturing.repository.FlowTemplateRepository;
import com.superhumans.repository.core.AuditEventRepository;
import com.superhumans.repository.core.UserRepository;
import com.superhumans.service.PermissionService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DelegationServiceTest {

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
    DelegationService service;

    User actor;
    User recipient;
    UUID instanceId;

    @BeforeEach
    void setUp() {
        requestRepository = mock(DelegationRequestRepository.class);
        itemRepository = mock(DelegationItemRepository.class);
        instanceRepository = mock(FlowInstanceRepository.class);
        templateRepository = mock(FlowTemplateRepository.class);
        userRepository = mock(UserRepository.class);
        permissionService = mock(PermissionService.class);
        snapshotParser = mock(TemplateSnapshotParser.class);
        auditEventFactory = mock(AuditEventFactory.class);
        auditEventRepository = mock(AuditEventRepository.class);
        auditEventSerializer = mock(AuditEventSerializer.class);
        auditWriter = mock(AuditEventWriter.class);
        auditOutbox = mock(AuditOutboxStore.class);
        service = new DelegationService(requestRepository, itemRepository, instanceRepository,
                templateRepository, userRepository, permissionService, snapshotParser,
                auditEventFactory, auditEventRepository, auditEventSerializer, auditWriter,
                auditOutbox);

        actor = User.builder().id(7L).login("prosthetist7").fullName("Олег Романюк")
                .role(UserRole.PROSTHETIST).deleted(false).build();
        recipient = User.builder().id(8L).login("prosthetist8").fullName("Ірина Шевчук")
                .role(UserRole.PROSTHETIST).deleted(false).build();
        instanceId = UUID.randomUUID();

        when(userRepository.findById(7L)).thenReturn(java.util.Optional.of(actor));
        when(userRepository.findById(8L)).thenReturn(java.util.Optional.of(recipient));
        when(userRepository.findAllById(any())).thenReturn(List.of(actor, recipient));
        when(permissionService.has(anyString())).thenReturn(true);
        when(permissionService.hasForRole(any(), anyString())).thenReturn(true);
        when(auditEventFactory.attachRequestContext(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(requestRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            DelegationRequest request = invocation.getArgument(0);
            if (request.getId() == null) {
                request.setId(UUID.randomUUID());
            }
            return request;
        });
        when(requestRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(itemRepository.saveAllAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(itemRepository.saveAll(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(itemRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void offerCreatesPendingRequestWithoutChangingAssignee() {
        FlowInstance instance = instance(7L, FlowInstanceStatus.IN_PROGRESS, 3);
        when(instanceRepository.findById(instanceId)).thenReturn(java.util.Optional.of(instance));
        when(itemRepository.existsByInstanceIdAndPendingTrue(instanceId)).thenReturn(false);
        DelegationItem item = item(null, instanceId, 7L);
        when(itemRepository.findByRequestId(any())).thenReturn(List.of(item));

        DelegationResponse response = service.offer(new DelegationOfferRequest(
                UUID.randomUUID(), 8L,
                List.of(new DelegationItemRequest(instanceId, 3)), null, false), 7L);

        assertThat(response.status()).isEqualTo("PENDING");
        assertThat(instance.getAssignedUserId()).isEqualTo(7L);
        verify(instanceRepository, never()).saveAndFlush(any());
        verify(auditWriter).append(any(AuditEvent.class));
    }

    @Test
    void acceptTransfersOwnershipAtomically() {
        DelegationRequest request = pendingRequest(false, Instant.now().plusSeconds(3600));
        DelegationItem item = item(request, instanceId, 7L);
        FlowInstance instance = instance(7L, FlowInstanceStatus.IN_PROGRESS, 3);
        when(requestRepository.findByIdForUpdate(request.getId())).thenReturn(java.util.Optional.of(request));
        when(itemRepository.findByRequestIdOrderByInstanceIdAsc(request.getId())).thenReturn(List.of(item));
        when(itemRepository.findByRequestId(request.getId())).thenReturn(List.of(item));
        when(instanceRepository.findByIdForUpdate(instanceId)).thenReturn(java.util.Optional.of(instance));
        when(instanceRepository.saveAndFlush(instance)).thenReturn(instance);

        DelegationResponse response = service.accept(request.getId(), 8L);

        assertThat(response.status()).isEqualTo("ACCEPTED");
        assertThat(instance.getAssignedUserId()).isEqualTo(8L);
        assertThat(request.getStatus()).isEqualTo(DelegationRequestStatus.ACCEPTED);
        assertThat(item.isPending()).isFalse();
        verify(instanceRepository).saveAndFlush(instance);
        verify(auditWriter).append(any(AuditEvent.class));
    }

    @Test
    void acceptMarksExpiredRequestAndDoesNotTransfer() {
        DelegationRequest request = pendingRequest(false, Instant.now().minusSeconds(1));
        DelegationItem item = item(request, instanceId, 7L);
        when(requestRepository.findByIdForUpdate(request.getId())).thenReturn(java.util.Optional.of(request));
        when(itemRepository.findByRequestId(request.getId())).thenReturn(List.of(item));

        assertThatThrownBy(() -> service.accept(request.getId(), 8L))
                .isInstanceOf(DelegationExpiredException.class);
        assertThat(request.getStatus()).isEqualTo(DelegationRequestStatus.EXPIRED);
        verify(instanceRepository, never()).saveAndFlush(any());
    }

    @Test
    void declineLeavesOwnershipUntouched() {
        DelegationRequest request = pendingRequest(false, Instant.now().plusSeconds(3600));
        DelegationItem item = item(request, instanceId, 7L);
        when(requestRepository.findByIdForUpdate(request.getId())).thenReturn(java.util.Optional.of(request));
        when(itemRepository.findByRequestId(request.getId())).thenReturn(List.of(item));

        DelegationResponse response = service.decline(request.getId(), 8L, "не встигаю");

        assertThat(response.status()).isEqualTo("DECLINED");
        assertThat(request.getStatus()).isEqualTo(DelegationRequestStatus.DECLINED);
        verify(instanceRepository, never()).saveAndFlush(any());
    }

    @Test
    void forceOfferRequiresReason() {
        when(permissionService.has("PROSTHETICS_INSTANCE_FORCE_DELEGATE")).thenReturn(true);
        when(permissionService.has("PROSTHETICS_INSTANCE_DELEGATE")).thenReturn(false);

        assertThatThrownBy(() -> service.offer(new DelegationOfferRequest(
                UUID.randomUUID(), 8L,
                List.of(new DelegationItemRequest(instanceId, 3)), null, true), 7L))
                .isInstanceOf(BadRequestException.class);
        verify(requestRepository, never()).saveAndFlush(any());
    }

    @Test
    void forceOfferAllowsForeignOwnedInstance() {
        when(permissionService.has("PROSTHETICS_INSTANCE_FORCE_DELEGATE")).thenReturn(true);
        when(permissionService.has("PROSTHETICS_INSTANCE_DELEGATE")).thenReturn(false);
        FlowInstance instance = instance(9L, FlowInstanceStatus.PAUSED, 4);
        when(instanceRepository.findById(instanceId)).thenReturn(java.util.Optional.of(instance));
        when(itemRepository.existsByInstanceIdAndPendingTrue(instanceId)).thenReturn(false);
        DelegationItem item = item(null, instanceId, 9L);
        when(itemRepository.findByRequestId(any())).thenReturn(List.of(item));

        DelegationResponse response = service.offer(new DelegationOfferRequest(
                UUID.randomUUID(), 8L,
                List.of(new DelegationItemRequest(instanceId, 4)), "заміна протезиста", true), 7L);

        assertThat(response.status()).isEqualTo("PENDING");
        assertThat(response.force()).isTrue();
        assertThat(instance.getAssignedUserId()).isEqualTo(9L);
        verify(instanceRepository, never()).saveAndFlush(any());
    }

    @Test
    void expirySweepMarksOverdueRequestAndEmitsScheduledAudit() {
        DelegationRequest request = pendingRequest(false, Instant.now().minusSeconds(1));
        when(requestRepository.findByStatusAndExpiresAtBefore(
                eq(DelegationRequestStatus.PENDING), any())).thenReturn(List.of(request));
        when(requestRepository.findByIdForUpdate(request.getId()))
                .thenReturn(java.util.Optional.of(request));
        when(itemRepository.findByRequestId(request.getId())).thenReturn(List.of());

        service.expireOverdueRequests();

        assertThat(request.getStatus()).isEqualTo(DelegationRequestStatus.EXPIRED);
        verify(auditWriter).append(any(AuditEvent.class));
    }

    @Test
    void cancelRejectsNonInitiatorWithoutForcePermission() {
        when(permissionService.has("PROSTHETICS_INSTANCE_FORCE_DELEGATE")).thenReturn(false);
        DelegationRequest request = pendingRequest(false, Instant.now().plusSeconds(3600));
        when(requestRepository.findByIdForUpdate(request.getId()))
                .thenReturn(java.util.Optional.of(request));

        assertThatThrownBy(() -> service.cancel(request.getId(), 9L))
                .isInstanceOf(NotFoundException.class);
        assertThat(request.getStatus()).isEqualTo(DelegationRequestStatus.PENDING);
        verify(requestRepository, never()).save(any());
    }

    @Test
    void recipientWithoutStepCompleteIsRejected() {
        when(permissionService.hasForRole(any(), eq("PROSTHETICS_STEP_COMPLETE"))).thenReturn(false);

        assertThatThrownBy(() -> service.offer(new DelegationOfferRequest(
                UUID.randomUUID(), 8L,
                List.of(new DelegationItemRequest(instanceId, 3)), null, false), 7L))
                .isInstanceOf(BusinessException.class);
        verify(requestRepository, never()).saveAndFlush(any());
    }

    private FlowInstance instance(Long ownerId, FlowInstanceStatus status, int version) {
        FlowInstance instance = FlowInstance.builder()
                .assignedUserId(ownerId)
                .originalAssignedUserId(ownerId)
                .status(status)
                .build();
        instance.setId(instanceId);
        instance.setVersion(version);
        return instance;
    }

    private DelegationRequest pendingRequest(boolean force, Instant expiresAt) {
        DelegationRequest request = DelegationRequest.builder()
                .initiatorUserId(7L)
                .recipientUserId(8L)
                .status(DelegationRequestStatus.PENDING)
                .force(force)
                .requestKey(UUID.randomUUID())
                .fingerprint("fingerprint")
                .expiresAt(expiresAt)
                .build();
        request.setId(UUID.randomUUID());
        return request;
    }

    private DelegationItem item(DelegationRequest request, UUID targetId, Long fromUserId) {
        DelegationItem item = DelegationItem.builder()
                .request(request)
                .instanceId(targetId)
                .fromUserId(fromUserId)
                .versionAtProposal(3)
                .pending(true)
                .build();
        item.setId(UUID.randomUUID());
        return item;
    }
}