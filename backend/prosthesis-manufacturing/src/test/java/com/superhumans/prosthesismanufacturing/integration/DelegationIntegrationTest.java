package com.superhumans.prosthesismanufacturing.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.superhumans.audit.AuditOutboxStore;
import com.superhumans.entity.core.AuthProvider;
import com.superhumans.entity.core.User;
import com.superhumans.entity.core.UserRole;
import com.superhumans.prosthesismanufacturing.dto.DelegationItemRequest;
import com.superhumans.prosthesismanufacturing.dto.DelegationOfferRequest;
import com.superhumans.prosthesismanufacturing.dto.DelegationResponse;
import com.superhumans.prosthesismanufacturing.dto.InstanceCreateRequest;
import com.superhumans.prosthesismanufacturing.dto.TemplateCreateRequest;
import com.superhumans.prosthesismanufacturing.dto.TemplatePatchRequest;
import com.superhumans.prosthesismanufacturing.entity.DelegationRequestStatus;
import com.superhumans.prosthesismanufacturing.entity.ElementType;
import com.superhumans.prosthesismanufacturing.entity.FlowInstance;
import com.superhumans.prosthesismanufacturing.entity.LimbSide;
import com.superhumans.prosthesismanufacturing.entity.OrderStatus;
import com.superhumans.prosthesismanufacturing.entity.ProductType;
import com.superhumans.prosthesismanufacturing.entity.ProstheticsOrder;
import com.superhumans.prosthesismanufacturing.entity.ProstheticsPatient;
import com.superhumans.prosthesismanufacturing.entity.StageType;
import com.superhumans.prosthesismanufacturing.entity.StepType;
import com.superhumans.prosthesismanufacturing.entity.TemplateStatus;
import com.superhumans.prosthesismanufacturing.repository.DelegationRequestRepository;
import com.superhumans.prosthesismanufacturing.repository.FlowInstanceRepository;
import com.superhumans.prosthesismanufacturing.repository.ProstheticsOrderRepository;
import com.superhumans.prosthesismanufacturing.repository.ProstheticsPatientRepository;
import com.superhumans.prosthesismanufacturing.service.DelegationExpiredException;
import com.superhumans.prosthesismanufacturing.service.DelegationService;
import com.superhumans.prosthesismanufacturing.service.FlowInstanceService;
import com.superhumans.prosthesismanufacturing.service.FlowTemplateService;
import com.superhumans.repository.core.UserRepository;
import com.superhumans.service.PermissionService;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Real-database proof for the delegation lifecycle (decisions 2026-12-01):
 * the offer leaves the owner untouched, acceptance transfers atomically,
 * the primary owner is inherited, and a strict audit row is appended in the
 * same transaction.
 */
@SpringBootTest(properties = "app.seed-data.enabled=false")
@Import(DelegationIntegrationTest.DelegationTestConfig.class)
@Transactional
class DelegationIntegrationTest {

    @TestConfiguration
    static class DelegationTestConfig {
        @Bean
        @Primary
        PermissionService permissionService() {
            PermissionService mock = mock(PermissionService.class);
            when(mock.has(anyString())).thenReturn(true);
            when(mock.hasForRole(any(), anyString())).thenReturn(true);
            return mock;
        }
    }

    @Autowired
    DelegationService delegationService;

    @Autowired
    FlowInstanceService instanceService;

    @Autowired
    FlowTemplateService templateService;

    @Autowired
    UserRepository userRepository;

    @Autowired
    ProstheticsPatientRepository patientRepository;

    @Autowired
    ProstheticsOrderRepository orderRepository;

    @Autowired
    FlowInstanceRepository instanceRepository;

    @Autowired
    DelegationRequestRepository requestRepository;

    @Autowired
    @Qualifier("prostheticsAuditOutboxStore")
    AuditOutboxStore auditOutbox;

    @Autowired
    @Qualifier("coreDataSource")
    DataSource coreDataSource;

    User actor;
    User recipient;
    User third;

    @BeforeEach
    void setUp() {
        alignUserIdentity();
        actor = userRepository.save(User.builder()
                .login("deleg-a-" + UUID.randomUUID().toString().substring(0, 20))
                .fullName("Тестовий Відправник")
                .role(UserRole.PROSTHETIST)
                .authProvider(AuthProvider.LOCAL)
                .build());
        recipient = userRepository.save(User.builder()
                .login("deleg-r-" + UUID.randomUUID().toString().substring(0, 20))
                .fullName("Тестовий Отримувач")
                .role(UserRole.PROSTHETIST)
                .authProvider(AuthProvider.LOCAL)
                .build());
        third = userRepository.save(User.builder()
                .login("deleg-c-" + UUID.randomUUID().toString().substring(0, 20))
                .fullName("Третій Протезист")
                .role(UserRole.PROSTHETIST)
                .authProvider(AuthProvider.LOCAL)
                .build());
    }

    @Test
    void offerLeavesOwnerUntouched_andAcceptTransfersWithStrictAudit() {
        UUID templateId = createTemplate();
        UUID instanceId = createInstance(templateId);
        int version = instanceRepository.findById(instanceId).orElseThrow().getVersion();

        DelegationResponse pending = delegationService.offer(new DelegationOfferRequest(
                UUID.randomUUID(),
                recipient.getId(),
                List.of(new DelegationItemRequest(instanceId, version)),
                null,
                false), actor.getId());

        assertThat(pending.status()).isEqualTo("PENDING");
        assertThat(instanceRepository.findById(instanceId).orElseThrow().getAssignedUserId())
                .isEqualTo(actor.getId());

        DelegationResponse accepted = delegationService.accept(pending.requestId(), recipient.getId());

        assertThat(accepted.status()).isEqualTo("ACCEPTED");
        FlowInstance after = instanceRepository.findById(instanceId).orElseThrow();
        assertThat(after.getAssignedUserId()).isEqualTo(recipient.getId());
        assertThat(after.getOriginalAssignedUserId()).isEqualTo(actor.getId());
        assertThat(requestRepository.findById(pending.requestId()).orElseThrow().getStatus())
                .isEqualTo(DelegationRequestStatus.ACCEPTED);
        assertThat(auditOutbox.findPendingByTarget("FlowInstance", instanceId.toString(), 10))
                .anyMatch(event -> "prosthetics.delegation.accept".equals(event.action()));
    }

    @Test
    void expiredRequestIsMarkedAndOwnerUnchanged() {
        UUID templateId = createTemplate();
        UUID instanceId = createInstance(templateId);
        int version = instanceRepository.findById(instanceId).orElseThrow().getVersion();
        DelegationResponse pending = delegationService.offer(new DelegationOfferRequest(
                UUID.randomUUID(), recipient.getId(),
                List.of(new DelegationItemRequest(instanceId, version)), null, false), actor.getId());

        var request = requestRepository.findById(pending.requestId()).orElseThrow();
        request.setExpiresAt(java.time.Instant.now().minusSeconds(1));
        requestRepository.saveAndFlush(request);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> delegationService.accept(pending.requestId(), recipient.getId()))
                .isInstanceOf(DelegationExpiredException.class);

        assertThat(requestRepository.findById(pending.requestId()).orElseThrow().getStatus())
                .isEqualTo(DelegationRequestStatus.EXPIRED);
        assertThat(instanceRepository.findById(instanceId).orElseThrow().getAssignedUserId())
                .isEqualTo(actor.getId());
    }

    @Test
    void expirySweepMarksOverdueRequestAndWritesScheduledAudit() {
        UUID templateId = createTemplate();
        UUID instanceId = createInstance(templateId);
        int version = instanceRepository.findById(instanceId).orElseThrow().getVersion();
        DelegationResponse pending = delegationService.offer(new DelegationOfferRequest(
                UUID.randomUUID(), recipient.getId(),
                List.of(new DelegationItemRequest(instanceId, version)), null, false), actor.getId());

        var request = requestRepository.findById(pending.requestId()).orElseThrow();
        request.setExpiresAt(java.time.Instant.now().minusSeconds(1));
        requestRepository.saveAndFlush(request);

        delegationService.expireOverdueRequests();

        assertThat(requestRepository.findById(pending.requestId()).orElseThrow().getStatus())
                .isEqualTo(DelegationRequestStatus.EXPIRED);
        assertThat(instanceRepository.findById(instanceId).orElseThrow().getAssignedUserId())
                .isEqualTo(actor.getId());
        assertThat(auditOutbox.findPendingByTarget(
                "DelegationRequest", pending.requestId().toString(), 10))
                .anyMatch(event -> "prosthetics.delegation.expire".equals(event.action()));
    }

    @Test
    void chainInheritsOriginalOwner() {
        UUID templateId = createTemplate();
        UUID instanceId = createInstance(templateId);
        int version = instanceRepository.findById(instanceId).orElseThrow().getVersion();
        DelegationResponse first = delegationService.offer(new DelegationOfferRequest(
                UUID.randomUUID(), recipient.getId(),
                List.of(new DelegationItemRequest(instanceId, version)), null, false), actor.getId());
        delegationService.accept(first.requestId(), recipient.getId());

        FlowInstance afterFirst = instanceRepository.findById(instanceId).orElseThrow();
        DelegationResponse second = delegationService.offer(new DelegationOfferRequest(
                UUID.randomUUID(), third.getId(),
                List.of(new DelegationItemRequest(instanceId, afterFirst.getVersion())), null, false),
                recipient.getId());
        delegationService.accept(second.requestId(), third.getId());

        FlowInstance afterSecond = instanceRepository.findById(instanceId).orElseThrow();
        assertThat(afterSecond.getAssignedUserId()).isEqualTo(third.getId());
        assertThat(afterSecond.getOriginalAssignedUserId()).isEqualTo(actor.getId());
        assertThat(requestRepository.findById(first.requestId()).orElseThrow().getStatus())
                .isEqualTo(DelegationRequestStatus.ACCEPTED);
        assertThat(requestRepository.findById(second.requestId()).orElseThrow().getStatus())
                .isEqualTo(DelegationRequestStatus.ACCEPTED);
    }

    private void alignUserIdentity() {
        new JdbcTemplate(coreDataSource).queryForObject(
                "SELECT setval(pg_get_serial_sequence('users','id'), "
                        + "COALESCE((SELECT MAX(id) FROM users), 0) + 1, false)",
                Long.class);
    }

    private UUID createTemplate() {
        var request = TemplateCreateRequest.builder()
                .name("TP-DELEG-" + UUID.randomUUID().toString().substring(0, 8))
                .productType(ProductType.LOWER_LIMB)
                .amputationLevel("generic_lower_limb")
                .limbSide(LimbSide.LEFT)
                .estimatedDurationMin(60)
                .stages(List.of(
                        TemplateCreateRequest.TemplateStageRequest.builder()
                                .name("Етап делегування")
                                .type(StageType.TECHNICAL)
                                .canSkip(false)
                                .requiresApproval(false)
                                .steps(List.of(
                                        TemplateCreateRequest.TemplateStepRequest.builder()
                                                .name("Крок делегування")
                                                .stepType(StepType.CHECKLIST)
                                                .mandatory(true)
                                                .allowBackward(true)
                                                .autoStartTimer(false)
                                                .normDurationMin(15)
                                                .elements(List.of(
                                                        TemplateCreateRequest.TemplateElementRequest.builder()
                                                                .elementType(ElementType.CHECKBOX)
                                                                .label("Крок виконано")
                                                                .required(true)
                                                                .build()))
                                                .build()))
                                .build()))
                .build();
        var response = templateService.create(request, actor.getId());
        templateService.update(response.getId(),
                TemplatePatchRequest.builder().status(TemplateStatus.ACTIVE).build(), actor.getId());
        return response.getId();
    }

    private UUID createInstance(UUID templateId) {
        ProstheticsPatient patient = patientRepository.save(ProstheticsPatient.builder()
                .pib("Тест Пацієнт")
                .birthDate(LocalDate.of(1990, 1, 1))
                .gender("Чоловіча")
                .amputationLevel("generic_lower_limb")
                .build());
        ProstheticsOrder order = orderRepository.save(ProstheticsOrder.builder()
                .orderNumber("PR-DELEG-" + UUID.randomUUID().toString().substring(0, 8))
                .patient(patient)
                .productType(ProductType.LOWER_LIMB)
                .limbSide(LimbSide.LEFT)
                .status(OrderStatus.NEW)
                .build());
        return instanceService.create(new InstanceCreateRequest(order.getId(), templateId), actor.getId()).getId();
    }
}