package com.superhumans.medicationsheet.sqlserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.superhumans.config.multidb.MedicationSqlServerLab;
import com.superhumans.exception.BadRequestException;
import com.superhumans.exception.VersionConflictException;
import com.superhumans.medicationsheet.controller.TestSecurityHelper;
import com.superhumans.medicationsheet.service.DrugInteractionCatalogService;
import com.superhumans.medicationsheet.service.DrugInteractionImportService;
import com.superhumans.medicationsheet.service.PrescriptionExecutionService;
import com.superhumans.medicationsheet.service.PrescriptionItemService;
import com.superhumans.medicationsheet.service.PrescriptionListService;
import com.superhumans.mis.MisService;
import jakarta.persistence.EntityManagerFactory;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {"app.seed-data.enabled=false", "app.audit.legacy-write-enabled=false"})
@ActiveProfiles(MedicationSqlServerLab.PROFILE)
@EnabledIfSystemProperty(named = "llp.workflow", matches = "true")
@Transactional("medTransactionManager")
class MedicationWorkflowLabTest {
    @MockitoBean
    private MisService mis;
    @Autowired
    private PrescriptionListService lists;
    @Autowired
    private PrescriptionItemService items;
    @Autowired
    private PrescriptionExecutionService executions;
    @Autowired
    private DrugInteractionImportService importer;
    @Autowired
    private DrugInteractionCatalogService catalog;
    @Autowired
    @Qualifier("medEntityManagerFactory")
    private EntityManagerFactory factory;
    @Autowired
    @Qualifier("medLazyDataSource")
    private DataSource source;

    @AfterEach
    void clearActor() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void catalogAndPublicationTimeShareMedicationTransaction() {
        TestSecurityHelper.admin().postProcessRequest(new MockHttpServletRequest());
        importer.importDataset(catalogDataset(), 3L);
        var med = SharedEntityManagerCreator.createSharedEntityManager(factory);
        med.flush();
        med.clear(); // Force JDBC extraction of the imported pair, including CHAR(64).
        assertThat(catalog.getCatalog(null, null, PageRequest.of(0, 50))
                .getPage().getTotalElements()).isEqualTo(1);
        var result = catalog.getCatalog("high", "альфа", PageRequest.of(0, 10));
        assertThat(result.getPage().getContent()).hasSize(1);
        assertThat(result.getSummary().getLastImportAt()).isNotBlank().isEqualTo(new JdbcTemplate(source)
                .queryForObject("SELECT setting_value FROM llp.catalog_metadata WHERE setting_key=?",
                        String.class, DrugInteractionImportService.LAST_IMPORT_KEY));
    }

    @Test
    void failedImportKeepsPreviousCatalogAndPublicationTime() {
        TestSecurityHelper.admin().postProcessRequest(new MockHttpServletRequest());
        importer.importDataset(catalogDataset(), 3L);
        var before = catalog.getCatalog("high", "альфа", PageRequest.of(0, 10));
        assertThat(before.getPage().getTotalElements()).isEqualTo(1);
        String importedAt = before.getSummary().getLastImportAt();
        assertThatThrownBy(() -> importer.importDataset("{broken".getBytes(StandardCharsets.UTF_8), 3L))
                .isInstanceOf(BadRequestException.class);
        var after = catalog.getCatalog("high", "альфа", PageRequest.of(0, 10));
        assertThat(after.getPage().getTotalElements()).isEqualTo(1);
        assertThat(after.getSummary().getLastImportAt()).isEqualTo(importedAt);
    }

    @Test
    void actualTimeCorrectionAndStaleVersionUseSqlServer() {
        UUID part = plan(1L);
        var execution = executions.execute(part, 2L, "user", "5 мг", null, null, null, null);
        Integer originalVersion = execution.getVersion();
        String administered = LocalDateTime.now().withNano(0)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"));
        var corrected = executions.updateActualTime(execution.getId(), 2L, "user",
                administered, null, "test correction", originalVersion);
        SharedEntityManagerCreator.createSharedEntityManager(factory).flush();
        assertThat(corrected.getAdministeredAtManual()).isTrue();
        assertThat(corrected.getAdministeredAt()).isEqualTo(LocalDateTime.parse(administered));
        assertThat(corrected.getComment()).contains("коригування");
        assertThat(corrected.getVersion()).isEqualTo(originalVersion + 1);
        assertThatThrownBy(() -> executions.updateActualTime(execution.getId(), 2L, "user",
                administered, null, "stale", originalVersion))
                .isInstanceOf(VersionConflictException.class);
    }

    private static byte[] catalogDataset() {
        return """
                {"drugs":[
                    {"id":"1","atc_code":"A01AA01","ukrainian_raw":"Альфа",
                     "drug_interactions":[{"atc_code":"B01AB02","severity":"high","interaction":"Приклад"}]},
                    {"id":"2","atc_code":"B01AB02","ukrainian_raw":"Бета"}]}
                """.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void categorySevenCannotBeExecutedWithoutWitness() {
        UUID part = plan(7L);
        assertThatThrownBy(() -> executions.execute(part, 2L, "user", "test", null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("другої особи");
    }

    @Test
    void unknownOrZeroCategoryFailsClosed() {
        UUID unknown = plan(null, -501L);
        assertThatThrownBy(() -> executions.execute(unknown, 2L, "user", "test", null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("другої особи");
        UUID zero = plan(0L, -502L);
        assertThatThrownBy(() -> executions.execute(zero, 2L, "user", "test", null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("другої особи");
    }

    @Test
    void knownOtherCategoryPersistsSingleExecution() {
        UUID part = plan(1L);
        var execution = executions.execute(part, 2L, "user", "test", null, null, null, null);
        assertThat(executions.latestByDayPartIds(java.util.List.of(part)).get(part).getId())
                .isEqualTo(execution.getId());
    }

    private UUID plan(Long category) {
        return plan(category, -501L);
    }

    private UUID plan(Long category, long patientId) {
        TestSecurityHelper.doctor().postProcessRequest(new MockHttpServletRequest());
        var list = lists.create(patientId);
        var item = items.addItem(list.getId(), "Синтетика", null, "Пероральний", null, category);
        var em = SharedEntityManagerCreator.createSharedEntityManager(factory);
        em.flush();
        em.clear();
        var part = items.getDays(item.getId()).getFirst().getDayParts().getFirst();
        items.planDose(part.getId(), "test", UUID.randomUUID(), 1L);
        TestSecurityHelper.nurse().postProcessRequest(new MockHttpServletRequest());
        return part.getId();
    }
}
