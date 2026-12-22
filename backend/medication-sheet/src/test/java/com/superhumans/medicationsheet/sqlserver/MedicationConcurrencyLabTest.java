package com.superhumans.medicationsheet.sqlserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.config.multidb.MedicationDatabaseConfig;
import com.superhumans.config.multidb.MedicationSqlServerLab;
import com.superhumans.exception.BusinessException;
import com.superhumans.medicationsheet.entity.PrescriptionList;
import com.superhumans.medicationsheet.repository.PrescriptionListRepository;
import com.superhumans.medicationsheet.repository.VitalSignDayRepository;
import com.superhumans.medicationsheet.repository.VitalSignEntryRepository;
import com.superhumans.medicationsheet.repository.VitalSignListRepository;
import com.superhumans.medicationsheet.service.PrescriptionListService;
import com.superhumans.medicationsheet.service.SqlServerPatientListLock;
import com.superhumans.medicationsheet.service.VitalSignService;
import com.superhumans.mis.MisService;
import jakarta.persistence.EntityManagerFactory;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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

/** SQL Server semantics that need real concurrent transactions, not H2/PG. */
@SpringJUnitConfig(MedicationDatabaseConfig.class)
@ActiveProfiles(MedicationSqlServerLab.PROFILE)
@EnabledIfSystemProperty(named = "llp.semantics", matches = "true")
class MedicationConcurrencyLabTest {
    private static final long PATIENT = -7101L;

    @Autowired
    private PrescriptionListRepository lists;
    @Autowired
    private VitalSignListRepository vitalLists;
    @Autowired
    private VitalSignDayRepository vitalDays;
    @Autowired
    private VitalSignEntryRepository vitalEntries;
    @Autowired
    @Qualifier("medEntityManagerFactory")
    private EntityManagerFactory factory;
    @Autowired
    @Qualifier("medTransactionManager")
    private PlatformTransactionManager tx;
    @Autowired
    @Qualifier("medLazyDataSource")
    private DataSource source;

    @AfterEach
    void cleanup() {
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.update("""
                DELETE FROM llp.vital_sign_entries
                WHERE day_id IN (
                    SELECT id FROM llp.vital_sign_days
                    WHERE vital_list_id IN (
                        SELECT id FROM llp.vital_sign_lists
                        WHERE prescription_list_id IN (
                            SELECT id FROM llp.prescription_lists WHERE patient_id=?)))
                """, PATIENT);
        jdbc.update("""
                DELETE FROM llp.vital_sign_days
                WHERE vital_list_id IN (
                    SELECT id FROM llp.vital_sign_lists
                    WHERE prescription_list_id IN (
                        SELECT id FROM llp.prescription_lists WHERE patient_id=?))
                """, PATIENT);
        jdbc.update("""
                DELETE FROM llp.vital_sign_lists
                WHERE prescription_list_id IN (
                    SELECT id FROM llp.prescription_lists WHERE patient_id=?)
                """, PATIENT);
        jdbc.update("DELETE FROM llp.prescription_lists WHERE patient_id=?", PATIENT);
    }

    @Test
    void concurrentGridProvisioningKeepsOneGrid() throws Exception {
        UUID listId = new TransactionTemplate(tx).execute(status -> lists.saveAndFlush(
                PrescriptionList.builder().patientId(PATIENT).status("Saved").build()).getId());
        var vitals = new VitalSignService(vitalLists, vitalDays, vitalEntries, lists,
                mock(DomainAuditEmitter.class), tx);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<UUID> first = pool.submit(() -> {
                start.await();
                return vitals.getOrCreate(listId).getId();
            });
            Future<UUID> second = pool.submit(() -> {
                start.await();
                return vitals.getOrCreate(listId).getId();
            });
            start.countDown();
            Set<UUID> ids = new HashSet<>();
            ids.add(first.get(20, TimeUnit.SECONDS));
            ids.add(second.get(20, TimeUnit.SECONDS));
            assertThat(ids).hasSize(1);
            Integer grids = new JdbcTemplate(source).queryForObject(
                    "SELECT COUNT(*) FROM llp.vital_sign_lists WHERE prescription_list_id=?",
                    Integer.class, listId);
            assertThat(grids).isOne();
            var days = vitals.getDays(ids.iterator().next());
            assertThat(days).hasSize(21);
            int entries = days.stream().mapToInt(day -> vitals.getEntries(day.getId()).size()).sum();
            assertThat(entries).isEqualTo(84);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentCreateWaitsForThePatientRangeLock() throws Exception {
        MisService mis = mock(MisService.class);
        when(mis.getPatient(anyLong())).thenReturn(Optional.empty());
        var lock = new SqlServerPatientListLock(factory);
        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        CountDownLatch secondAcquired = new CountDownLatch(1);
        var service = new PrescriptionListService(lists, mock(DomainAuditEmitter.class), mis, patientId -> {
            secondStarted.countDown();
            lock.lock(patientId);
            secondAcquired.countDown();
        });
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = pool.submit(() -> new TransactionTemplate(tx).executeWithoutResult(status -> {
                lock.lock(PATIENT);
                lists.saveAndFlush(PrescriptionList.builder()
                        .patientId(PATIENT).status("Saved").build());
                lockHeld.countDown();
                await(secondStarted);
                assertBlocked(secondAcquired);
            }));
            assertThat(lockHeld.await(10, TimeUnit.SECONDS)).isTrue();
            Future<String> second = pool.submit(() -> {
                return new TransactionTemplate(tx).execute(status -> {
                    try {
                        service.create(PATIENT);
                        return "created";
                    } catch (BusinessException rejected) {
                        return "rejected";
                    }
                });
            });
            first.get(15, TimeUnit.SECONDS);
            assertThat(second.get(15, TimeUnit.SECONDS)).isEqualTo("rejected");
            assertThat(secondAcquired.getCount()).isZero();
            Integer active = new JdbcTemplate(source).queryForObject("""
                    SELECT COUNT(*) FROM llp.prescription_lists
                    WHERE patient_id=? AND (is_deleted=0 OR is_deleted IS NULL)
                      AND status <> 'Finished'
                    """, Integer.class, PATIENT);
            assertThat(active).isOne();
        } finally {
            pool.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Concurrent test barrier timed out");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    private static void assertBlocked(CountDownLatch acquired) {
        try {
            assertThat(acquired.await(250, TimeUnit.MILLISECONDS))
                    .as("second transaction acquired the patient lock before the first committed")
                    .isFalse();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }
}
