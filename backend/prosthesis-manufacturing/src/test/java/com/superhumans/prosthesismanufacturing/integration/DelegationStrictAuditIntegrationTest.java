package com.superhumans.prosthesismanufacturing.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.superhumans.audit.AuditEventFactory;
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
import com.superhumans.prosthesismanufacturing.service.DelegationService;
import com.superhumans.prosthesismanufacturing.service.FlowInstanceService;
import com.superhumans.prosthesismanufacturing.service.FlowTemplateService;
import com.superhumans.repository.core.UserRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Strict-audit negative proof: when the prosth outbox append throws, the whole
 * accept transaction rolls back — the owner stays A and the request stays
 * PENDING. The test commits its fixture on purpose, so this proof does not
 * rely on the test transaction's rollback semantics.
 */
@SpringBootTest(properties = "app.seed-data.enabled=false")
@Import(DelegationIntegrationTest.DelegationTestConfig.class)
class DelegationStrictAuditIntegrationTest {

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
    @Qualifier("prosthDataSource")
    DataSource prosthDataSource;

    @Autowired
    @Qualifier("coreDataSource")
    DataSource coreDataSource;

    @MockitoBean
    AuditEventFactory auditEventFactory;

    User actor;
    User recipient;
    UUID templateId;
    String patientId;
    UUID orderId;
    UUID instanceId;
    UUID requestId;

    @BeforeEach
    void setUp() {
        alignUserIdentity();
        when(auditEventFactory.attachRequestContext(any())).thenAnswer(invocation -> invocation.getArgument(0));
        actor = userRepository.save(User.builder()
                .login("deleg-strict-a-" + UUID.randomUUID().toString().substring(0, 16))
                .fullName("Тестовий Відправник")
                .role(UserRole.PROSTHETIST)
                .authProvider(AuthProvider.LOCAL)
                .build());
        recipient = userRepository.save(User.builder()
                .login("deleg-strict-r-" + UUID.randomUUID().toString().substring(0, 16))
                .fullName("Тестовий Отримувач")
                .role(UserRole.PROSTHETIST)
                .authProvider(AuthProvider.LOCAL)
                .build());
        templateId = createTemplate();
        instanceId = createInstance(templateId);
        int version = instanceRepository.findById(instanceId).orElseThrow().getVersion();
        DelegationResponse pending = delegationService.offer(new DelegationOfferRequest(
                UUID.randomUUID(), recipient.getId(),
                List.of(new DelegationItemRequest(instanceId, version)), null, false), actor.getId());
        requestId = pending.requestId();
    }

    @AfterEach
    void cleanUp() {
        JdbcTemplate prosth = new JdbcTemplate(prosthDataSource);
        prosth.update("delete from prosthetics_delegation_items where request_id = ?", requestId);
        prosth.update("delete from prosthetics_delegation_requests where id = ?", requestId);
        prosth.update("delete from prosthetics_step_executions where instance_id = ?", instanceId);
        prosth.update("delete from prosthetics_flow_instances where id = ?", instanceId);
        prosth.update("delete from prosthetics_template_elements where step_id in ("
                + "select id from prosthetics_template_steps where stage_id in ("
                + "select id from prosthetics_template_stages where template_id = ?))", templateId);
        prosth.update("delete from prosthetics_template_steps where stage_id in ("
                + "select id from prosthetics_template_stages where template_id = ?)", templateId);
        prosth.update("delete from prosthetics_template_stages where template_id = ?", templateId);
        prosth.update("delete from prosthetics_flow_templates where id = ?", templateId);
        prosth.update("delete from prosthetics_orders where id = ?", orderId);
        prosth.update("delete from prosthetics_patients where id = ?", patientId);
        new JdbcTemplate(coreDataSource).update(
                "delete from users where id in (?, ?)", actor.getId(), recipient.getId());
    }

    @Test
    void acceptRollsBackOwnerAndRequestWhenStrictAuditWriteFails() {
        doThrow(new IllegalStateException("audit outbox unavailable"))
                .when(auditEventFactory).attachRequestContext(any());

        assertThatThrownBy(() -> delegationService.accept(requestId, recipient.getId()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("audit outbox unavailable");

        FlowInstance after = instanceRepository.findById(instanceId).orElseThrow();
        assertThat(after.getAssignedUserId()).isEqualTo(actor.getId());
        assertThat(requestRepository.findById(requestId).orElseThrow().getStatus())
                .isEqualTo(DelegationRequestStatus.PENDING);
    }

    private void alignUserIdentity() {
        new JdbcTemplate(coreDataSource).queryForObject(
                "SELECT setval(pg_get_serial_sequence('users','id'), "
                        + "COALESCE((SELECT MAX(id) FROM users), 0) + 1, false)",
                Long.class);
    }

    private UUID createTemplate() {
        var request = TemplateCreateRequest.builder()
                .name("TP-DELEG-STRICT-" + UUID.randomUUID().toString().substring(0, 8))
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

    private UUID createInstance(UUID targetTemplateId) {
        ProstheticsPatient patient = patientRepository.save(ProstheticsPatient.builder()
                .pib("Тест Пацієнт")
                .birthDate(LocalDate.of(1990, 1, 1))
                .gender("Чоловіча")
                .amputationLevel("generic_lower_limb")
                .build());
        ProstheticsOrder order = orderRepository.save(ProstheticsOrder.builder()
                .orderNumber("PR-DELEG-STRICT-" + UUID.randomUUID().toString().substring(0, 8))
                .patient(patient)
                .productType(ProductType.LOWER_LIMB)
                .limbSide(LimbSide.LEFT)
                .status(OrderStatus.NEW)
                .build());
        patientId = patient.getId();
        orderId = order.getId();
        return instanceService.create(new InstanceCreateRequest(order.getId(), targetTemplateId), actor.getId()).getId();
    }
}
