package com.superhumans.medicationsheet.sqlserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.audit.AuditEventFactory;
import com.superhumans.audit.AuditMetrics;
import com.superhumans.medicationsheet.pdf.PrescriptionPdfDataLoader;
import com.superhumans.medicationsheet.repository.PrescriptionDayPartRepository;
import com.superhumans.medicationsheet.repository.PrescriptionItemDayRepository;
import com.superhumans.medicationsheet.repository.PrescriptionItemRepository;
import com.superhumans.medicationsheet.repository.VitalSignDayRepository;
import com.superhumans.medicationsheet.repository.VitalSignEntryRepository;
import com.superhumans.medicationsheet.repository.VitalSignListRepository;
import com.superhumans.medicationsheet.service.PrescriptionItemService;
import com.superhumans.medicationsheet.service.VitalSignService;
import com.superhumans.mis.MisService;
import com.superhumans.repository.core.SystemSettingsRepository;
import com.superhumans.repository.core.UserRepository;
import com.superhumans.service.AuditService;

import com.superhumans.config.multidb.MedicationDatabaseConfig;
import com.superhumans.audit.AuditActionDefinition;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.AuditEventSerializer;
import com.superhumans.audit.SqlServerAuditOutboxStore;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import com.superhumans.config.multidb.MedicationSqlServerLab;
import com.superhumans.medicationsheet.entity.PrescriptionList;
import com.superhumans.medicationsheet.repository.PrescriptionListRepository;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import org.springframework.data.repository.Repository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringJUnitConfig(MedicationDatabaseConfig.class)
@ActiveProfiles(MedicationSqlServerLab.PROFILE)
@EnabledIfSystemProperty(named = "llp.lab", matches = "true")
class MedicationSqlServerLabTest {
    @Autowired
    private ApplicationContext context;
    @Autowired
    private PrescriptionListRepository lists;
    @Autowired
    @Qualifier("medLazyDataSource")
    private DataSource source;
    @Autowired
    private PlatformTransactionManager tx;
    @Autowired
    private EntityManagerFactory factory;
    @Autowired
    @Qualifier("medDataSource")
    private HikariDataSource pool;

    @Test
    void independentSessionsSupportFilteredIndexesAndProtectSchemaHistory() throws Exception {
        try (var first = pool.getConnection(); var second = pool.getConnection()) {
            for (var connection : java.util.List.of(first, second)) {
                try (var statement = connection.createStatement();
                        var result = statement.executeQuery("""
                                SELECT SESSIONPROPERTY('QUOTED_IDENTIFIER'), SESSIONPROPERTY('ANSI_NULLS'),
                                       SESSIONPROPERTY('ANSI_PADDING'), SESSIONPROPERTY('ANSI_WARNINGS'),
                                       SESSIONPROPERTY('ARITHABORT'), SESSIONPROPERTY('CONCAT_NULL_YIELDS_NULL'),
                                       SESSIONPROPERTY('NUMERIC_ROUNDABORT')
                                """)) {
                    assertThat(result.next()).isTrue();
                    for (int column = 1; column <= 7; column++) {
                        assertThat(result.getObject(column)).isEqualTo(column == 7 ? 0 : 1);
                    }
                }
                try (var statement = connection.createStatement()) {
                    assertThatThrownBy(() -> statement.execute(
                            "UPDATE llp.schema_history SET schema_version=schema_version WHERE 1=0"))
                            .isInstanceOfSatisfying(java.sql.SQLException.class,
                                    error -> assertThat(error.getErrorCode()).isEqualTo(229));
                }
            }
        }
    }

    @org.junit.jupiter.api.RepeatedTest(10)
    void outboxJoinsTransactionAndIgnoresStaleLease() {
        var store = new SqlServerAuditOutboxStore(source, tx,
                new AuditEventSerializer(new tools.jackson.databind.ObjectMapper()));
        UUID id = UUID.randomUUID();
        var event = event(id);
        new TransactionTemplate(tx).executeWithoutResult(status -> {
            status.setRollbackOnly();
            assertThat(store.pendingCount()).isZero();
            store.append(event);
            assertThat(store.oldestPendingAt()).isPresent();
            assertThat(store.findPendingByTarget("PrescriptionList", id.toString(), 1)).hasSize(1);
            assertThat(store.claimBatch(1, 60).getFirst().auditId()).isEqualTo(id);
            store.scheduleRetry(id, 1, 3, 0, "RETRY");
            assertThat(store.claimBatch(1, 60).getFirst().attempts()).isEqualTo(2);
            store.markDelivered(id, 1);
            assertThat(store.pendingCount()).isOne();
            store.markDelivered(id, 2);
            assertThat(store.pendingCount()).isZero();
            assertThat(store.pruneDeliveredBefore(Instant.now().plusSeconds(60))).isPositive();
        });
        assertThat(new JdbcTemplate(source).queryForObject(
                "SELECT COUNT(*) FROM llp.audit_outbox WHERE audit_id=?", Integer.class, id.toString())).isZero();

        var emitter = new DomainAuditEmitter(new AuditEventFactory(), null,
                java.util.List.of(store), mock(AuditMetrics.class));
        var list = PrescriptionList.builder().patientId(-102L).status("Saved").build();
        assertThatThrownBy(() -> new TransactionTemplate(tx).executeWithoutResult(status -> {
            lists.saveAndFlush(list);
            emitter.emit("medication", () -> event);
            emitter.emit("medication", () -> event); // duplicate audit PK must abort the clinical insert
        })).isInstanceOf(IllegalStateException.class).hasMessage("Required local audit append failed");
        assertThat(lists.findById(list.getId())).isEmpty();
        assertThat(store.pendingCount()).isZero();
    }

    @Test
    void deadLetterIsNotReclaimableAndStaleDeliveryIsIgnored() {
        var store = new SqlServerAuditOutboxStore(source, tx,
                new AuditEventSerializer(new tools.jackson.databind.ObjectMapper()));
        UUID id = UUID.randomUUID();
        new TransactionTemplate(tx).executeWithoutResult(status -> {
            status.setRollbackOnly();
            store.append(event(id));
            assertThat(store.claimBatch(1, 60).getFirst().attempts()).isOne();
            store.scheduleRetry(id, 1, 1, 0, "FAILED");
            assertThat(store.pendingCount()).isZero();
            assertThat(store.oldestPendingAt()).isEmpty();
            assertThat(store.findPendingByTarget("PrescriptionList", id.toString(), 1)).isEmpty();
            assertThat(store.claimBatch(1, 60)).isEmpty();
            // A stale worker must not resurrect a DEAD row.
            store.markDelivered(id, 1);
            assertThat(store.claimBatch(1, 60)).isEmpty();
        });
        assertThat(new JdbcTemplate(source).queryForObject(
                "SELECT COUNT(*) FROM llp.audit_outbox WHERE audit_id=?", Integer.class,
                id.toString())).isZero();
    }

    private static AuditEvent event(UUID id) {
        return AuditEvent.builder().auditId(id).occurredAt(Instant.now())
                .actor(new AuditEvent.AuditActor(AuditEvent.ActorType.USER, "42", "doctor",
                        null, Set.of("DOCTOR"), null, null))
                .eventClass(AuditActionDefinition.EventClass.BUSINESS)
                .module("medication").functionalArea("prescription-list").action("medication.list.create")
                .actionType(AuditActionDefinition.ActionType.CREATE)
                .target(new AuditEvent.AuditTarget("PrescriptionList", id.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS).source(AuditEvent.AuditSource.WEB_UI).build();
    }

    @Test
    void readsPdfProjectionAndProvisionsBothGrids() {
        var emitter = mock(DomainAuditEmitter.class);
        var items = new PrescriptionItemService(context.getBean(PrescriptionItemRepository.class),
                context.getBean(PrescriptionItemDayRepository.class),
                context.getBean(PrescriptionDayPartRepository.class), lists, mock(AuditService.class), emitter);
        var vitals = new VitalSignService(context.getBean(VitalSignListRepository.class),
                context.getBean(VitalSignDayRepository.class), context.getBean(VitalSignEntryRepository.class),
                lists, emitter, tx);
        var loader = new PrescriptionPdfDataLoader(factory, tx, tx, mock(SystemSettingsRepository.class),
                mock(UserRepository.class), mock(MisService.class));
        new TransactionTemplate(tx).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var list = lists.saveAndFlush(PrescriptionList.builder().patientId(-101L).status("Saved").build());
            var item = items.addItem(list.getId(), "Синтетичний", null, "Пероральний", null, 7L);
            var em = SharedEntityManagerCreator.createSharedEntityManager(factory);
            em.flush();
            em.clear();
            var days = items.getDays(item.getId());
            assertThat(days).hasSize(21);
            assertThat(days.getFirst().getDayParts()).hasSize(4);
            var part = days.getFirst().getDayParts().getFirst();
            part.setIsPlanned(true);
            part.setDose("тест");
            em.flush();
            assertThat(loader.load(list.getId()).snapshot().rows()).singleElement()
                    .satisfies(row -> assertThat(row.part().id()).isEqualTo(part.getId()));
            var grid = vitals.getOrCreate(list.getId());
            var vitalDays = vitals.getDays(grid.getId());
            assertThat(vitalDays).hasSize(21);
            assertThat(vitals.getEntries(vitalDays.getFirst().getId())).hasSize(4);
        });
    }

    @Test
    void oneMedicationEmfAndLazyPoolWithoutLiquibaseOrSeed() {
        assertThat(context.getBeanNamesForType(EntityManagerFactory.class)).hasSize(1);
        assertThat(context.getBeanNamesForType(Repository.class)).hasSize(11);
        assertThat(context.containsBean("medLiquibase")).isFalse();
        assertThat(context.containsBean("seedDataInitializer")).isFalse();
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
    }

    @Test
    void sharedConnectionAndRollback() {
        assertThat(context.containsBean("medLiquibase")).isFalse();
        var jdbc = new JdbcTemplate(source);
        var em = SharedEntityManagerCreator.createSharedEntityManager(factory);
        var list = PrescriptionList.builder().patientId(-101L).documentName("Тест Ґ №").status("Saved").build();
        new TransactionTemplate(tx).executeWithoutResult(status -> {
            status.setRollbackOnly();
            lists.saveAndFlush(list);
            em.clear();
            assertThat(lists.findById(list.getId()).orElseThrow().getDocumentName()).isEqualTo("Тест Ґ №");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM llp.prescription_lists WHERE id=?",
                    Integer.class, list.getId().toString())).isOne();
        });
        assertThat(lists.findById(list.getId())).isEmpty();
    }
}
