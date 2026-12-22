package com.superhumans.medicationsheet.sqlserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.config.multidb.MedicationDatabaseConfig;
import com.superhumans.config.multidb.MedicationSqlServerLab;
import com.superhumans.exception.BusinessException;
import com.superhumans.medicationsheet.entity.PrescriptionItem;
import com.superhumans.medicationsheet.repository.PrescriptionDayPartRepository;
import com.superhumans.medicationsheet.repository.PrescriptionItemDayRepository;
import com.superhumans.medicationsheet.repository.PrescriptionItemRepository;
import com.superhumans.medicationsheet.repository.PrescriptionListRepository;
import com.superhumans.medicationsheet.service.HandoverPrescriptionDirectoryAdapter;
import com.superhumans.medicationsheet.service.PrescriptionItemService;
import com.superhumans.mis.MisService;
import com.superhumans.service.AuditService;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Day, planning and ordering rules on real SQL Server transactions. */
@SpringJUnitConfig(MedicationDatabaseConfig.class)
@ActiveProfiles(MedicationSqlServerLab.PROFILE)
@EnabledIfSystemProperty(named = "llp.semantics", matches = "true")
class MedicationItemLabTest {
    private static final long PATIENT = -7102L;

    @Autowired
    private PrescriptionListRepository lists;
    @Autowired
    private PrescriptionItemRepository items;
    @Autowired
    private PrescriptionItemDayRepository days;
    @Autowired
    private PrescriptionDayPartRepository parts;
    @Autowired
    @Qualifier("medEntityManagerFactory")
    private EntityManagerFactory factory;
    @Autowired
    @Qualifier("medTransactionManager")
    private PlatformTransactionManager tx;
    @Autowired
    @Qualifier("medLazyDataSource")
    private DataSource source;

    private UUID listId;

    @AfterEach
    void cleanup() {
        JdbcTemplate jdbc = new JdbcTemplate(source);
        if (listId == null) {
            jdbc.update("DELETE FROM llp.prescription_lists WHERE patient_id=?", PATIENT);
            return;
        }
        jdbc.update("""
                DELETE FROM llp.prescription_executions
                WHERE day_part_id IN (
                    SELECT id FROM llp.prescription_day_parts
                    WHERE day_id IN (
                        SELECT id FROM llp.prescription_item_days
                        WHERE item_id IN (SELECT id FROM llp.prescription_items WHERE list_id=?)))
                """, listId);
        jdbc.update("""
                DELETE FROM llp.prescription_day_parts
                WHERE day_id IN (
                    SELECT id FROM llp.prescription_item_days
                    WHERE item_id IN (SELECT id FROM llp.prescription_items WHERE list_id=?))
                """, listId);
        jdbc.update("""
                DELETE FROM llp.prescription_item_days
                WHERE item_id IN (SELECT id FROM llp.prescription_items WHERE list_id=?)
                """, listId);
        jdbc.update("DELETE FROM llp.prescription_items WHERE list_id=?", listId);
        jdbc.update("DELETE FROM llp.prescription_lists WHERE id=?", listId);
    }

    @Test
    void handoverDirectoryUsesStableIdsVersionsAndItems() {
        listId = new TransactionTemplate(tx).execute(status -> lists.saveAndFlush(
                com.superhumans.medicationsheet.entity.PrescriptionList.builder()
                        .patientId(PATIENT).departmentId(19L).status("Saved").build()).getId());
        var service = new PrescriptionItemService(items, days, parts, lists,
                mock(AuditService.class), mock(DomainAuditEmitter.class));
        new TransactionTemplate(tx).executeWithoutResult(status -> {
            service.addItem(listId, "Перший", null, "Пероральний", null, 1L);
            service.addItem(listId, "Другий", null, "Пероральний", null, 1L);
        });
        MisService mis = mock(MisService.class);
        when(mis.getAllPatients()).thenReturn(List.of());
        var adapter = new HandoverPrescriptionDirectoryAdapter(lists, items, mis);
        assertThat(adapter.listActiveByDepartment(19L)).anySatisfy(ref -> {
            assertThat(ref.id()).isEqualTo(listId);
            assertThat(ref.version()).isZero();
            assertThat(ref.itemCount()).isEqualTo(2);
            assertThat(ref.departmentId()).isEqualTo(19L);
        });
        var snapshot = adapter.load(listId).orElseThrow();
        assertThat(snapshot.id()).isEqualTo(listId);
        assertThat(snapshot.version()).isZero();
        assertThat(snapshot.items()).hasSize(2);

        var list = lists.findById(listId).orElseThrow();
        list.setStatus("Finished");
        lists.saveAndFlush(list);
        assertThat(adapter.listActiveByDepartment(19L))
                .noneMatch(ref -> ref.id().equals(listId));

        list = lists.findById(listId).orElseThrow();
        list.setDeleted(true);
        lists.saveAndFlush(list);
        assertThat(adapter.load(listId)).isEmpty();
    }

    @Test
    void dayPlanningAndOrderingRulesSurviveSqlServer() {
        listId = new TransactionTemplate(tx).execute(status -> lists.saveAndFlush(
                com.superhumans.medicationsheet.entity.PrescriptionList.builder()
                        .patientId(PATIENT).status("Saved").build()).getId());
        var service = new PrescriptionItemService(items, days, parts, lists,
                mock(AuditService.class), mock(DomainAuditEmitter.class));
        var em = org.springframework.orm.jpa.SharedEntityManagerCreator
                .createSharedEntityManager(factory);
        new TransactionTemplate(tx).executeWithoutResult(status -> {
            PrescriptionItem item = service.addItem(listId, "Тест", null, "Пероральний", null, 7L);
            em.flush();
            em.clear();
            assertThat(service.getDays(item.getId())).hasSize(21);
            for (int i = 0; i < 21; i++) {
                service.addDay(item.getId());
            }
            em.flush();
            em.clear();
            assertThat(service.getDays(item.getId())).hasSize(42);
            assertThatThrownBy(() -> service.addDay(item.getId()))
                    .isInstanceOf(BusinessException.class);

            PrescriptionItem second = service.addItem(listId, "Другий", null, "Пероральний", null, 1L);
            assertThat(second.getSortOrder()).isEqualTo(1);
            em.flush();
            em.clear();
            var part = service.getDays(second.getId()).getFirst().getDayParts().getFirst();
            service.planDose(part.getId(), "5 мг", UUID.randomUUID(), 1L);
            service.markPlannedFinished(part.getId(), UUID.randomUUID(), 1L);
            var restored = service.restoreToPlanned(part.getId(), UUID.randomUUID(), 1L);
            assertThat(restored.getIsPlanned()).isTrue();
            assertThat(restored.getIsPlannedFinished()).isFalse();
            assertThat(restored.getDose()).isEqualTo("5 мг");

            em.flush();
            em.clear();
            var completedDay = service.getDays(second.getId()).getFirst();
            var completedPart = completedDay.getDayParts().getFirst();
            completedPart.setIsCompleted(true);
            parts.saveAndFlush(completedPart);
            assertThatThrownBy(() -> service.removeDay(second.getId(), completedDay.getId(), 1L))
                    .isInstanceOf(BusinessException.class);

            PrescriptionItem third = service.addItem(listId, "Третій", null, "Пероральний", null, null);
            em.flush();
            em.clear();
            List<com.superhumans.medicationsheet.entity.PrescriptionItemDay> thirdDays =
                    service.getDays(third.getId());
            for (int i = 0; i < 20; i++) {
                service.removeDay(third.getId(), thirdDays.get(i).getId(), 1L);
            }
            assertThatThrownBy(() -> service.removeDay(third.getId(),
                    thirdDays.get(20).getId(), 1L)).isInstanceOf(BusinessException.class);
        });
    }
}
