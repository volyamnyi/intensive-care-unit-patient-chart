package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;

import com.superhumans.entity.core.User;
import com.superhumans.entity.core.UserRole;
import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import com.superhumans.repository.core.UserRepository;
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

    @Test
    void repeatedRegistrationOfTheSameMisDepartmentReusesTheExistingRow() {
        UserRepository users = org.mockito.Mockito.mock(UserRepository.class);
        User hod = User.builder().id(100L).login("hod").role(UserRole.HEAD_OF_DEPARTMENT).deleted(false).build();
        org.mockito.Mockito.when(users.findByRole(UserRole.HEAD_OF_DEPARTMENT)).thenReturn(List.of(hod));
        var svc = new HandoverDepartmentService(jdbc, () -> null,
                java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC), null, users);

        var first = svc.rename(new HandoverService.Actor(999, "ADMINISTRATOR"), UUID.randomUUID(),
                new HandoverDepartmentService.NameInput("Реабілітація", null, 37L));
        assertFalse(first.created());
        assertEquals(rehab, first.departmentId());
        var second = svc.rename(new HandoverService.Actor(999, "ADMINISTRATOR"), UUID.randomUUID(),
                new HandoverDepartmentService.NameInput("Реабілітація", null, 37L));
        assertFalse(second.created());
        assertEquals(rehab, second.departmentId());
        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM handover_departments WHERE mis_department_id = 37", Long.class));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM handover_department_members "
                + "WHERE department_id = ? AND user_id = 100", Long.class, rehab));
        assertEquals(Boolean.FALSE, jdbc.queryForObject("SELECT manages_assignments FROM handover_department_members "
                + "WHERE department_id = ? AND user_id = 2", Boolean.class, rehab));
    }

    @Test
    void registeringAnotherLabelForTheSameMisDepartmentRenamesTheExistingRow() {
        var service = new HandoverDepartmentService(jdbc, () -> null,
                java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC));
        var renamed = service.rename(new HandoverService.Actor(10, "ADMINISTRATOR"), UUID.randomUUID(),
                new HandoverDepartmentService.NameInput("Реабілітаційне відділення", null, 37L));
        assertEquals(rehab, renamed.departmentId());
        assertFalse(renamed.created());
        assertEquals("Реабілітаційне відділення", renamed.name());
        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM handover_departments WHERE mis_department_id = 37", Long.class));
        assertEquals("Реабілітаційне відділення", jdbc.queryForObject(
                "SELECT name FROM handover_departments WHERE department_id = ?", String.class, rehab));
    }

    @Test
    void anExistingRowCannotBeSilentlyReboundToAnotherMisDepartment() {
        var service = new HandoverDepartmentService(jdbc, () -> null,
                java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC));
        var failure = assertThrows(HandoverFailure.class, () -> service.rename(
                new HandoverService.Actor(10, "ADMINISTRATOR"), surgery,
                new HandoverDepartmentService.NameInput("Хірургія", null, 37L)));
        assertEquals(422, failure.status());
        assertEquals(19L, jdbc.queryForObject(
                "SELECT mis_department_id FROM handover_departments WHERE department_id = ?", Long.class, surgery));
    }

    @Test
    void registryShowsEveryMappedDepartmentToADelegatedManagerWhileTheClinicalListStaysScoped() {
        var permissions = org.mockito.Mockito.mock(com.superhumans.service.PermissionService.class);
        org.mockito.Mockito.when(permissions.hasForRole(UserRole.HEAD_OF_DEPARTMENT,
                com.superhumans.entity.core.PermissionCodes.HANDOVER_DEPARTMENT_MANAGE)).thenReturn(true);
        var service = new HandoverDepartmentService(jdbc, () -> null,
                java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC), permissions);
        var hod = new HandoverService.Actor(2, "HEAD_OF_DEPARTMENT");

        var registry = service.registry(hod);
        assertEquals(2, registry.size());
        assertEquals(List.of(37L, 19L), registry.stream()
                .map(HandoverDepartmentService.Option::misDepartmentId).toList());
        assertEquals(1, service.list(hod).size());
        assertEquals(37L, service.list(hod).getFirst().misDepartmentId());

        var forbidden = assertThrows(HandoverFailure.class,
                () -> service.registry(new HandoverService.Actor(1, "DOCTOR")));
        assertEquals(403, forbidden.status());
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

    @org.junit.jupiter.api.Test
    void registeringDepartmentAutoAssignsCounterpartRole() {
        UserRepository users = org.mockito.Mockito.mock(UserRepository.class);
        User hod = User.builder().id(100L).login("hod").role(UserRole.HEAD_OF_DEPARTMENT).deleted(false).build();
        User admin = User.builder().id(200L).login("admin").role(UserRole.ADMINISTRATOR).deleted(false).build();
        User doctor = User.builder().id(300L).login("doc").role(UserRole.DOCTOR).deleted(false).build();
        // findByRole(HEAD_OF_DEPARTMENT) -> hod; findByRole(ADMINISTRATOR) -> admin
        org.mockito.Mockito.when(users.findByRole(UserRole.HEAD_OF_DEPARTMENT)).thenReturn(List.of(hod));
        org.mockito.Mockito.when(users.findByRole(UserRole.ADMINISTRATOR)).thenReturn(List.of(admin));
        org.mockito.Mockito.when(users.findByRole(UserRole.DOCTOR)).thenReturn(List.of(doctor));
        var perm = org.mockito.Mockito.mock(com.superhumans.service.PermissionService.class);
        org.mockito.Mockito.when(perm.hasForRole(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(true);
        var svc = new HandoverDepartmentService(jdbc, () -> null,
                java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC), perm, users);

        // Administrator registers -> all HODs are assigned automatically.
        UUID deptAdmin = UUID.randomUUID();
        svc.rename(new HandoverService.Actor(999, "ADMINISTRATOR"), deptAdmin,
                new HandoverDepartmentService.NameInput("Тест", null, 999L));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM handover_department_members WHERE department_id = ? AND user_id = 100", Long.class, deptAdmin));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM handover_department_members WHERE department_id = ? AND user_id = 300", Long.class, deptAdmin));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM handover_department_members WHERE department_id = ? AND user_id = 200", Long.class, deptAdmin));

        // HOD registers -> all administrators are assigned automatically.
        UUID deptHod = UUID.randomUUID();
        svc.rename(new HandoverService.Actor(100, "HEAD_OF_DEPARTMENT"), deptHod,
                new HandoverDepartmentService.NameInput("Тест2", null, 888L));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM handover_department_members WHERE department_id = ? AND user_id = 200", Long.class, deptHod));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM handover_department_members WHERE department_id = ? AND user_id = 100", Long.class, deptHod));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM handover_department_members WHERE department_id = ? AND user_id = 300", Long.class, deptHod));
    }
}