package com.superhumans.medicationsheet.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.superhumans.medicationsheet.controller.TestSecurityHelper;
import com.superhumans.medicationsheet.entity.PrescriptionItem;
import com.superhumans.medicationsheet.entity.PrescriptionList;
import com.superhumans.medicationsheet.repository.PrescriptionItemRepository;
import com.superhumans.medicationsheet.repository.PrescriptionListRepository;
import com.superhumans.medicationsheet.service.PrescriptionItemService;
import jakarta.persistence.EntityManagerFactory;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

/**
 * #474: the MIS medicine package name is snapshotted on the prescription item
 * and survives a real write/read (Liquibase {@code med/032}). The value is
 * stored verbatim; only a blank value degrades to {@code null} ("package
 * unknown" - the row does not blink, it is NOT fail-closed).
 */
@SpringBootTest(properties = "app.seed-data.enabled=false")
@Transactional("medTransactionManager")
class PrescriptionItemPackageIntegrationTest {

    private static final String BLOOD_COMPONENTS = "Компоненти та препарати крові";

    @Autowired
    @Qualifier("medEntityManagerFactory")
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private PrescriptionItemService itemService;

    @Autowired
    private PrescriptionListRepository listRepository;

    @Autowired
    private PrescriptionItemRepository itemRepository;

    private TestEm em;
    private UUID listId;

    @BeforeEach
    void setUp() {
        TestSecurityHelper.doctor().postProcessRequest(new MockHttpServletRequest());
        em = new TestEm(EntityManagerFactoryUtils.getTransactionalEntityManager(entityManagerFactory));
        PrescriptionList list = em.persistFlushFind(PrescriptionList.builder()
                .patientId(990_474L)
                .documentName("#474 package snapshot")
                .status("Saved")
                .build());
        listId = list.getId();
    }

    @AfterEach
    void clearActor() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void addItem_persistsTheExactMisPackageName() {
        PrescriptionItem created = itemService.addItem(
                listId, "Еритроцитарна маса", null, "IV", "stat", 5L, BLOOD_COMPONENTS);
        em.flush();
        em.clear();

        PrescriptionItem stored = itemRepository.findById(created.getId()).orElseThrow();
        assertThat(stored.getMedicinePackageName()).isEqualTo(BLOOD_COMPONENTS);
        assertThat(stored.getMedicineCategoryId()).isEqualTo(5L);
    }

    @Test
    void addItem_keepsThePackageNullWhenTheResolvedValueIsBlank() {
        PrescriptionItem created = itemService.addItem(
                listId, "Paracetamol", "N02BE01", "PO", "BID", 1L, "   ");
        em.flush();
        em.clear();

        PrescriptionItem stored = itemRepository.findById(created.getId()).orElseThrow();
        assertThat(stored.getMedicinePackageName()).isNull();
        assertThat(stored.getMedicineCategoryId()).isEqualTo(1L);
    }

    @Test
    void addItem_legacyOverloadLeavesThePackageUnknown() {
        PrescriptionItem created = itemService.addItem(listId, "Aspirin", null, "PO", "BID", 3L);
        em.flush();
        em.clear();

        PrescriptionItem stored = itemRepository.findById(created.getId()).orElseThrow();
        assertThat(stored.getMedicinePackageName()).isNull();
    }
}
