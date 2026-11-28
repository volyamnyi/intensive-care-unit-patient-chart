package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;

import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import liquibase.integration.spring.SpringLiquibase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** Department options come from explicit MIS list scopes; ICU without a MIS scope is not selectable. */
class HandoverDepartmentServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-27T06:00:00Z");
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private final UUID surgery = UUID.randomUUID();
    private final UUID rehab = UUID.randomUUID();

    @BeforeEach
    void setup() throws Exception {
        JdbcDataSource raw = new JdbcDataSource();
        raw.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL");
        ds = new SingleConnectionDataSource(raw.getConnection(), true);
        var migration = new SpringLiquibase();
        migration.setDataSource(ds);
        migration.setChangeLog("classpath:/db/handover/db.changelog-master.yaml");
        migration.afterPropertiesSet();
        jdbc = new JdbcTemplate(ds);
        jdbc.update("INSERT INTO handover_departments (department_id, name, parent_name, mis_department_id, "
                        + "updated_at, updated_by) VALUES (?, 'Хірургія', NULL, 19, ?, 1), "
                        + "(?, 'Реабілітація', NULL, 37, ?, 1)",
                surgery, Timestamp.from(NOW), rehab, Timestamp.from(NOW));
        jdbc.update("INSERT INTO handover_departments (department_id, name, parent_name, mis_department_id, "
                        + "updated_at, updated_by) VALUES (?, 'ICU (інтенсивна терапія)', 'Хірургія', NULL, ?, 1)",
                UUID.randomUUID(), Timestamp.from(NOW));
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active, manages_assignments) "
                + "VALUES (?, 1, TRUE, TRUE), (?, 2, TRUE, FALSE)", surgery, rehab);
        UUID handover = UUID.randomUUID();
        jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, incoming_doctor_id, "
                        + "revision, version, status, created_at) VALUES (?, ?, ?, 1, 2, 1, 0, 'DRAFT', ?)",
                handover, surgery, LocalDate.of(2026, 11, 26), Timestamp.from(NOW));
        jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues) "
                + "VALUES (?, 1, 'Synthetic', TRUE)", handover);
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void clinicianSeesOnlyOwnPrescriptionListDepartmentsWithCounts() {
        var service = service(2, 0);
        var options = service.list(new HandoverService.Actor(1, "DOCTOR"));
        assertEquals(1, options.size());
        assertEquals(surgery, options.getFirst().id());
        assertEquals("Хірургія", options.getFirst().name());
        assertTrue(options.getFirst().member());
        assertTrue(options.getFirst().managesAssignments());
        assertEquals(2L, options.getFirst().activeEpisodes());
        assertEquals(LocalDate.of(2026, 11, 26), options.getFirst().lastHandoverDate());
        assertEquals(1, service.list(new HandoverService.Actor(2, "DOCTOR")).size());
        assertTrue(service.list(new HandoverService.Actor(99, "DOCTOR")).isEmpty());
    }

    @Test
    void administratorSeesOnlyMappedDepartmentsAndIcuWithoutMisScopeIsNotSelectable() {
        var service = service(2, 0);
        var options = service.list(new HandoverService.Actor(10, "ADMINISTRATOR"));
        assertEquals(2, options.size());
        assertEquals(List.of("Реабілітація", "Хірургія"), options.stream()
                .map(HandoverDepartmentService.Option::name).toList());
        assertTrue(options.stream().noneMatch(option -> option.name().startsWith("ICU")));
    }

    @Test
    void missingPrescriptionDirectoryStillListsMappedDepartmentsWithoutInventingCounts() {
        var service = new HandoverDepartmentService(jdbc, () -> null);
        var doctor = service.list(new HandoverService.Actor(1, "DOCTOR"));
        assertEquals(1, doctor.size());
        assertNull(doctor.getFirst().activeEpisodes());
    }

    @Test
    void labelsAndMisMappingAreAdminManagedAndNeverExposeRawIdAsName() {
        var clock = java.time.Clock.fixed(Instant.parse("2026-11-28T06:00:00Z"), java.time.ZoneOffset.UTC);
        var service = new HandoverDepartmentService(jdbc, () -> null, clock);
        var renamed = service.rename(new HandoverService.Actor(10, "ADMINISTRATOR"), surgery,
                new HandoverDepartmentService.NameInput("Хірургія", null, 19L));
        assertEquals("Хірургія", renamed.name());
        assertEquals(19L, renamed.misDepartmentId());
        assertEquals(403, assertThrows(HandoverFailure.class, () -> service.rename(
                new HandoverService.Actor(1, "DOCTOR"), surgery,
                new HandoverDepartmentService.NameInput("Самопризначення", null, 19L))).status());
        assertEquals(400, assertThrows(HandoverFailure.class, () -> service.rename(
                new HandoverService.Actor(10, "ADMINISTRATOR"), surgery,
                new HandoverDepartmentService.NameInput("  ", null, 19L))).status());
        assertEquals(400, assertThrows(HandoverFailure.class, () -> service.rename(
                new HandoverService.Actor(10, "ADMINISTRATOR"), surgery,
                new HandoverDepartmentService.NameInput("Хірургія", null, -1L))).status());
    }

    private HandoverDepartmentService service(int surgeryLists, int rehabLists) {
        HandoverPrescriptionDirectory directory = new HandoverPrescriptionDirectory() {
            @Override
            public List<ListRef> listActiveByDepartment(long departmentId) {
                int count = departmentId == 19 ? surgeryLists : departmentId == 37 ? rehabLists : 0;
                return java.util.stream.IntStream.range(0, count)
                        .mapToObj(index -> new ListRef(UUID.randomUUID(), 1000 + index, "Пацієнт " + index,
                                departmentId, null, "Листок", "Saved", 1, 1))
                        .toList();
            }

            @Override
            public java.util.Optional<ListSnapshot> load(UUID listId) {
                return java.util.Optional.empty();
            }
        };
        return new HandoverDepartmentService(jdbc, () -> directory);
    }
}