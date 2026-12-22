package com.superhumans.prosthesismanufacturing.integration;

import com.superhumans.prosthesismanufacturing.entity.*;
import com.superhumans.prosthesismanufacturing.entity.ElementType;
import com.superhumans.prosthesismanufacturing.repository.*;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "app.seed-data.enabled=false")
@Transactional("prosthTransactionManager")
class ProsthesisRepositoryTest {

    @Autowired
    @Qualifier("prosthEntityManagerFactory")
    private EntityManagerFactory entityManagerFactory;

    private TestEm em;

    @BeforeEach
    void setUpEntityManager() {
        em = new TestEm(EntityManagerFactoryUtils.getTransactionalEntityManager(entityManagerFactory));
    }

    @Autowired
    ProstheticsPatientRepository patientRepository;

    @Autowired
    ProstheticsOrderRepository orderRepository;

    @Autowired
    FlowTemplateRepository templateRepository;

    @Autowired
    TemplateStageRepository stageRepository;

    @Autowired
    TemplateStepRepository stepRepository;

    @Autowired
    TemplateElementRepository elementRepository;

    @Autowired
    FlowInstanceRepository instanceRepository;

    @Autowired
    StepExecutionRepository executionRepository;

    @Autowired
    ResourceUsageRepository resourceUsageRepository;

    @Autowired
    EvidenceFileRepository evidenceFileRepository;

    @Autowired
    FailureSnapshotRepository snapshotRepository;

    @Test
    void shouldPersistAndReadPatientAndOrder() {
        ProstheticsPatient patient = ProstheticsPatient.builder()
                .pib("Сніжко Оксана Володимирівна")
                .birthDate(LocalDate.of(1978, 5, 12))
                .gender("female")
                .heightCm(168)
                .weightKg(72)
                .amputationLevel("передпліччя")
                .stump("[{\"label\":\"19 см\",\"value\":\"19\"}]")
                .build();
        em.persistAndFlush(patient);

        ProstheticsOrder order = ProstheticsOrder.builder()
                .orderNumber("ПВ-26-0413")
                .patient(patient)
                .prosthesisType("протез передпліччя")
                .productType(ProductType.UPPER_LIMB)
                .limbSide(LimbSide.RIGHT)
                .doctorName("Бондаренко І.П.")
                .prescriptionDate(LocalDate.of(2026, 7, 10))
                .materials("[{\"name\":\"термопласт\",\"qty\":2}]")
                .status(OrderStatus.NEW)
                .build();
        em.persistAndFlush(order);

        List<ProstheticsPatient> foundPatients = patientRepository.findByPibContainingIgnoreCase("сніжко");
        assertThat(foundPatients).hasSize(1);
        assertThat(foundPatients.get(0).getStump()).isEqualTo("[{\"label\":\"19 см\",\"value\":\"19\"}]");

        List<ProstheticsOrder> foundOrders = orderRepository.findByPatientId(patient.getId());
        assertThat(foundOrders).hasSize(1);
        ProstheticsOrder found = foundOrders.get(0);
        assertThat(found.getOrderNumber()).isEqualTo("ПВ-26-0413");
        assertThat(found.getProductType()).isEqualTo(ProductType.UPPER_LIMB);
        assertThat(found.getMaterials()).isEqualTo("[{\"name\":\"термопласт\",\"qty\":2}]");
    }

    @Test
    void shouldPersistAndReadFullTemplateTree() {
        FlowTemplate template = FlowTemplate.builder()
                .name("TP-UL-01-REPO-TREE")
                .templateVersion(1)
                .productType(ProductType.UPPER_LIMB)
                .amputationLevel("передпліччя")
                .limbSide(LimbSide.LEFT)
                .status(TemplateStatus.ACTIVE)
                .estimatedDurationMin(240)
                .build();
        em.persistAndFlush(template);

        TemplateStage stageOne = TemplateStage.builder()
                .template(template)
                .orderIndex(0)
                .name("Підготовка")
                .type(StageType.TECHNICAL)
                .build();
        TemplateStage stageTwo = TemplateStage.builder()
                .template(template)
                .orderIndex(1)
                .name("Складання")
                .type(StageType.TECHNICAL)
                .build();
        em.persistAndFlush(stageOne);
        em.persistAndFlush(stageTwo);

        TemplateStep step = TemplateStep.builder()
                .stage(stageOne)
                .orderIndex(0)
                .name("Зняття мірок")
                .stepType(StepType.MEASUREMENT)
                .mandatory(true)
                .normDurationMin(30)
                .build();
        em.persistAndFlush(step);

        TemplateElement element = TemplateElement.builder()
                .step(step)
                .orderIndex(0)
                .elementType(ElementType.NUMERIC_INPUT)
                .label("Обхват кукси")
                .required(true)
                .unit("см")
                .minValue(new BigDecimal("10.0"))
                .maxValue(new BigDecimal("60.0"))
                .options("{\"units\":[\"см\"]}")
                .validationRules("{\"required\":true}")
                .build();
        em.persistAndFlush(element);

        List<TemplateStage> stages = stageRepository.findByTemplateIdOrderByOrderIndex(template.getId());
        assertThat(stages).hasSize(2);
        assertThat(stages.get(0).getName()).isEqualTo("Підготовка");
        assertThat(stages.get(1).getName()).isEqualTo("Складання");

        List<TemplateStep> steps = stepRepository.findByStageIdOrderByOrderIndex(stageOne.getId());
        assertThat(steps).hasSize(1);
        assertThat(steps.get(0).getStepType()).isEqualTo(StepType.MEASUREMENT);
        assertThat(steps.get(0).getNormDurationMin()).isEqualTo(30);

        List<TemplateElement> elements = elementRepository.findByStepIdOrderByOrderIndex(step.getId());
        assertThat(elements).hasSize(1);
        TemplateElement foundElement = elements.get(0);
        assertThat(foundElement.getElementType()).isEqualTo(ElementType.NUMERIC_INPUT);
        assertThat(foundElement.getMinValue()).isEqualByComparingTo("10.0");
        assertThat(foundElement.getMaxValue()).isEqualByComparingTo("60.0");
        assertThat(foundElement.getOptions()).isEqualTo("{\"units\":[\"см\"]}");
        assertThat(foundElement.getValidationRules()).isEqualTo("{\"required\":true}");

        boolean exists = templateRepository.existsByNameAndTemplateVersion("TP-UL-01-REPO-TREE", 1);
        assertThat(exists).isTrue();
    }

    @Test
    void shouldProvisionDefaultActiveTemplatesWithoutSeedData() {
        // Reference data comes from Liquibase (prosth/037), not from data-prosth.sql:
        // production runs with app.seed-data.enabled=false, so the migration must
        // provide the ACTIVE technology routes the setup screen lists.
        FlowTemplate upper = templateRepository
                .findById(UUID.fromString("c0000001-0000-0000-0000-000000000001"))
                .orElseThrow();
        assertThat(upper.getName()).isEqualTo("TP-UL-01");
        assertThat(upper.getProductType()).isEqualTo(ProductType.UPPER_LIMB);
        assertThat(upper.getStatus()).isEqualTo(TemplateStatus.ACTIVE);

        FlowTemplate upperDraft = templateRepository
                .findById(UUID.fromString("c0000004-0000-0000-0000-000000000004"))
                .orElseThrow();
        assertThat(upperDraft.getName()).isEqualTo("TP-UL-02");
        assertThat(upperDraft.getProductType()).isEqualTo(ProductType.UPPER_LIMB);
        assertThat(upperDraft.getStatus()).isEqualTo(TemplateStatus.ACTIVE);
        List<TemplateStage> upperDraftStages = stageRepository.findByTemplateIdOrderByOrderIndex(upperDraft.getId());
        assertThat(upperDraftStages).hasSize(10);
        assertThat(upperDraftStages).extracting(TemplateStage::getOrderIndex)
                .containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
        List<TemplateStep> outerSocket = stepRepository.findByStageIdOrderByOrderIndex(upperDraftStages.get(5).getId());
        assertThat(outerSocket).extracting(TemplateStep::getOrderIndex).containsExactly(1, 2, 3);
        assertThat(outerSocket).extracting(TemplateStep::getId).containsExactly(
                UUID.fromString("e0000112-0000-0000-0000-000000000112"),
                UUID.fromString("e0000113-0000-0000-0000-000000000113"),
                UUID.fromString("e0000123-0000-0000-0000-000000000123"));
        // 24 steps: prosth/041 added the three «Обробка …» steps (e0000121–e0000123)
        // to stages 3, 5 and 6 of the operation card.
        assertThat(upperDraftStages.stream()
                .map(stage -> stepRepository.findByStageIdOrderByOrderIndex(stage.getId()).size())
                .toList()).containsExactly(3, 2, 3, 3, 3, 3, 2, 2, 2, 1);

        FlowTemplate lower = templateRepository
                .findById(UUID.fromString("c0000003-0000-0000-0000-000000000003"))
                .orElseThrow();
        assertThat(lower.getName()).isEqualTo("TP-LL-02");
        assertThat(lower.getProductType()).isEqualTo(ProductType.LOWER_LIMB);
        assertThat(lower.getAmputationLevel()).isEqualTo("generic_lower_limb");
        assertThat(lower.getStatus()).isEqualTo(TemplateStatus.ACTIVE);

        List<TemplateStage> stages = stageRepository.findByTemplateIdOrderByOrderIndex(lower.getId());
        assertThat(stages).hasSize(10);

        List<TemplateElement> measurementElements = elementRepository
                .findByStepIdOrderByOrderIndex(UUID.fromString("e0000020-0000-0000-0000-000000000020"));
        assertThat(measurementElements)
                .filteredOn(e -> "Стегно, R".equals(e.getLabel()) || "Стегно, L".equals(e.getLabel()))
                .hasSize(2)
                .allSatisfy(e -> assertThat(e.getElementType()).isEqualTo(ElementType.CHECKBOX));
    }

    @Test
    void shouldPersistAndReadInstanceWithExecutions() {
        ProstheticsPatient patient = ProstheticsPatient.builder()
                .pib("Гаврилюк Тарас Олексійович")
                .build();
        em.persistAndFlush(patient);

        ProstheticsOrder order = ProstheticsOrder.builder()
                .orderNumber("ПВ-26-0414")
                .patient(patient)
                .status(OrderStatus.NEW)
                .build();
        em.persistAndFlush(order);

        FlowTemplate template = FlowTemplate.builder()
                .name("TP-UL-01")
                .templateVersion(2)
                .productType(ProductType.UPPER_LIMB)
                .status(TemplateStatus.ACTIVE)
                .build();
        em.persistAndFlush(template);

        UUID stageId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();

        FlowInstance instance = FlowInstance.builder()
                .templateId(template.getId())
                .patientId(patient.getId())
                .orderId(order.getId())
                .assignedUserId(21L)
                .status(FlowInstanceStatus.IN_PROGRESS)
                .currentStageId(stageId)
                .currentStepId(stepId)
                .startTime(LocalDateTime.now())
                .totalActiveSeconds(600L)
                .templateSnapshot("{\"name\":\"TP-UL-01\",\"version\":2}")
                .build();
        em.persistAndFlush(instance);

        StepExecution execution = StepExecution.builder()
                .instance(instance)
                .stageId(stageId)
                .stepId(stepId)
                .attemptNumber(1)
                .status(StepExecutionStatus.IN_PROGRESS)
                .activeSeconds(600L)
                .values("{\"e1\":\"42\"}")
                .build();
        em.persistAndFlush(execution);

        ResourceUsage usage = ResourceUsage.builder()
                .instance(instance)
                .stepExecution(execution)
                .material("Термопласт")
                .qty(new BigDecimal("2.0"))
                .unit("кг")
                .minutes(45)
                .recordedBy(21L)
                .build();
        em.persistAndFlush(usage);

        EvidenceFile evidence = EvidenceFile.builder()
                .stepExecution(execution)
                .fileName("foto.png")
                .mimeType("image/png")
                .sizeBytes(2048L)
                .checksum("abc123")
                .fileData(new byte[]{9, 8, 7})
                .build();
        em.persistAndFlush(evidence);

        FailureSnapshot snapshot = FailureSnapshot.builder()
                .instance(instance)
                .category("матеріали")
                .description("Закінчився термопласт")
                .snapshot("{\"stage\":\"" + stageId + "\"}")
                .build();
        em.persistAndFlush(snapshot);

        List<FlowInstance> byAssignee = instanceRepository.findByAssignedUserId(21L);
        assertThat(byAssignee).hasSize(1);
        assertThat(byAssignee.get(0).getStatus()).isEqualTo(FlowInstanceStatus.IN_PROGRESS);
        assertThat(byAssignee.get(0).getTemplateSnapshot()).isEqualTo("{\"name\":\"TP-UL-01\",\"version\":2}");

        List<StepExecution> executions = executionRepository.findByInstanceId(instance.getId());
        assertThat(executions).hasSize(1);
        assertThat(executions.get(0).getValues()).isEqualTo("{\"e1\":\"42\"}");

        List<ResourceUsage> usages = resourceUsageRepository.findByInstanceId(instance.getId());
        assertThat(usages).hasSize(1);
        assertThat(usages.get(0).getMaterial()).isEqualTo("Термопласт");

        List<EvidenceFile> evidenceFiles = evidenceFileRepository.findByStepExecutionId(execution.getId());
        assertThat(evidenceFiles).hasSize(1);
        assertThat(evidenceFiles.get(0).getChecksum()).isEqualTo("abc123");
        assertThat(evidenceFiles.get(0).getFileData()).containsExactly(9, 8, 7);

        Optional<FailureSnapshot> foundSnapshot = snapshotRepository.findByInstanceId(instance.getId());
        assertThat(foundSnapshot).isPresent();
        assertThat(foundSnapshot.get().getCategory()).isEqualTo("матеріали");

        em.clear();
        List<FlowInstance> instances = instanceRepository.findByOrderId(order.getId());
        assertThat(instances).hasSize(1);
        assertThat(instances.get(0).getAssignedUserId()).isEqualTo(21L);
    }

    @Test
    void shouldEnforceUniqueStepExecutionAttempt() {
        ProstheticsPatient patient = ProstheticsPatient.builder()
                .pib("Мельник Ірина Петрівна")
                .build();
        em.persistAndFlush(patient);

        ProstheticsOrder order = ProstheticsOrder.builder()
                .orderNumber("ПВ-26-0415")
                .patient(patient)
                .status(OrderStatus.NEW)
                .build();
        em.persistAndFlush(order);

        FlowTemplate template = FlowTemplate.builder()
                .name("TP-UL-01-REPO-UNIQUE")
                .templateVersion(1)
                .productType(ProductType.UPPER_LIMB)
                .status(TemplateStatus.ACTIVE)
                .build();
        em.persistAndFlush(template);

        FlowInstance instance = FlowInstance.builder()
                .templateId(template.getId())
                .orderId(order.getId())
                .status(FlowInstanceStatus.NEW)
                .build();
        em.persistAndFlush(instance);

        UUID stageId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();

        StepExecution first = StepExecution.builder()
                .instance(instance)
                .stageId(stageId)
                .stepId(stepId)
                .attemptNumber(1)
                .build();
        em.persistAndFlush(first);

        StepExecution duplicate = StepExecution.builder()
                .instance(instance)
                .stageId(stageId)
                .stepId(stepId)
                .attemptNumber(1)
                .build();
        em.persist(duplicate);

        assertThatThrownBy(() -> em.flush())
                .isInstanceOf(ConstraintViolationException.class);
    }
}
