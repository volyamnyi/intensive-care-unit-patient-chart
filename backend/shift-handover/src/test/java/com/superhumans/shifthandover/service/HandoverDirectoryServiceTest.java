package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.superhumans.entity.core.User;
import com.superhumans.entity.core.UserRole;
import com.superhumans.repository.core.UserRepository;
import java.util.List;
import java.util.UUID;
import liquibase.integration.spring.SpringLiquibase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** Directory scoping and ordering; no id is entered by the client. */
class HandoverDirectoryServiceTest {
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private UserRepository users;
    private final UUID department = UUID.randomUUID();
    private final UUID otherDepartment = UUID.randomUUID();
    private HandoverService core;

    @BeforeEach
    void setup() throws Exception {
        JdbcDataSource raw = new JdbcDataSource();
        raw.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL");
        ds = new SingleConnectionDataSource(raw.getConnection(), true);
        SpringLiquibase migration = new SpringLiquibase();
        migration.setDataSource(ds);
        migration.setChangeLog("classpath:/db/handover/db.changelog-master.yaml");
        migration.afterPropertiesSet();
        jdbc = new JdbcTemplate(ds);
        var tx = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.support.JdbcTransactionManager(ds));
        core = new HandoverService(jdbc, tx, java.time.Clock.systemUTC(), (id, revision, operation, actorId) -> {}, HandoverAuditFixture.silent());
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active, manages_assignments) "
                        + "VALUES (?, 1, TRUE, TRUE), (?, 2, TRUE, TRUE), (?, 3, TRUE, FALSE), (?, 4, TRUE, TRUE)",
                department, department, department, otherDepartment);
        jdbc.update("INSERT INTO handover_departments (department_id, name, mis_department_id, updated_at, updated_by) "
                        + "VALUES (?, 'Синтетичне відділення', 19, ?, 1)",
                department, java.sql.Timestamp.from(java.time.Instant.parse("2026-11-27T06:00:00Z")));
        users = mock(UserRepository.class);
        User beta = user(1, "beta", "Beta Doctor", UserRole.DOCTOR, false);
        User nurse = user(2, "nurse", "Nurse", UserRole.NURSE, false);
        User alpha = user(3, "alpha", "Alpha Head", UserRole.HEAD_OF_DEPARTMENT, false);
        User other = user(4, "other", "Other Doctor", UserRole.DOCTOR, false);
        when(users.findAllById(any())).thenReturn(List.of(beta, nurse, alpha, other));
        when(users.findByRole(UserRole.DOCTOR)).thenReturn(List.of(beta, other));
        when(users.findByRole(UserRole.HEAD_OF_DEPARTMENT)).thenReturn(List.of(alpha));
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void headOfDepartmentSeesAllActiveClinicalDoctorsWithoutMembershipRows() {
        var service = service(directory());
        var doctors = service.doctors(new HandoverService.Actor(10, "HEAD_OF_DEPARTMENT"), department);
        assertEquals(List.of("Alpha Head", "Beta Doctor", "Other Doctor"), doctors.stream()
                .map(HandoverDirectoryService.Doctor::fullName).toList());
    }

    @Test
    void doctorGetsOnlyClinicalMembersOfOwnDepartmentInStableOrder() {
        var service = service(directory().add(UUID.randomUUID(), 900002, 19, "Saved", 1)
                .add(UUID.randomUUID(), 900001, 19, "Saved", 1));
        var doctors = service.doctors(new HandoverService.Actor(1, "DOCTOR"), department);
        assertEquals(List.of("Alpha Head", "Beta Doctor"), doctors.stream()
                .map(HandoverDirectoryService.Doctor::fullName).toList());
        assertEquals(3L, doctors.getFirst().userId());
        assertEquals(2, service.prescriptionLists(new HandoverService.Actor(1, "DOCTOR"), department).size());
        verify(users).findAllById(any());
    }

    @Test
    void prescriptionListsAreActiveOnlyAndSortedByPatientThenId() {
        var service = service(directory().add(UUID.randomUUID(), 900002, 19, "Finished", 1)
                .add(UUID.randomUUID(), 900001, 19, "Saved", 2)
                .add(UUID.randomUUID(), 900003, 19, "Saved", 1));
        var lists = service.prescriptionLists(new HandoverService.Actor(1, "DOCTOR"), department);
        assertEquals(2, lists.size());
        assertEquals(900001L, lists.getFirst().patientId());
        assertEquals("Saved", lists.getFirst().status());
        assertEquals(2, lists.getFirst().version());
        assertEquals(900003L, lists.getLast().patientId());
    }

    @Test
    void outsiderAndForeignDepartmentAreNotFoundButAdministratorHasAccess() {
        var service = service(directory().add(UUID.randomUUID(), 900001, 19, "Saved", 1));
        assertEquals(404, assertThrows(HandoverFailure.class, () -> service.doctors(
                new HandoverService.Actor(99, "DOCTOR"), department)).status());
        assertEquals(404, assertThrows(HandoverFailure.class, () -> service.prescriptionLists(
                new HandoverService.Actor(99, "DOCTOR"), department)).status());
        assertEquals(3, service.doctors(new HandoverService.Actor(10, "ADMINISTRATOR"), department).size());
        assertEquals(1, service.prescriptionLists(
                new HandoverService.Actor(10, "ADMINISTRATOR"), department).size());
    }

    @Test
    void listDirectoryCarriesPatientNameForDisplayAfterTheNumber() {
        var service = service(directory().add(UUID.randomUUID(), 900001, 19, "Saved", 1));
        var list = service.prescriptionLists(new HandoverService.Actor(1, "DOCTOR"), department).getFirst();
        assertEquals(900001L, list.patientId());
        assertEquals("Пацієнт 900001", list.patientName());
    }

    @Test
    void missingSourceOrEmptyMembershipReturnsNoInventedRows() {
        var noSource = new HandoverDirectoryService(core, jdbc, users);
        assertEquals(503, assertThrows(HandoverFailure.class, () -> noSource.prescriptionLists(
                new HandoverService.Actor(1, "DOCTOR"), department)).status());
        jdbc.update("DELETE FROM handover_department_members WHERE department_id = ?", department);
        var service = service(directory());
        assertEquals(404, assertThrows(HandoverFailure.class, () -> service.doctors(
                new HandoverService.Actor(10, "ADMINISTRATOR"), UUID.randomUUID())).status());
    }

    @Test
    void deletedAndNonClinicalMembersAreExcluded() {
        User beta = user(1, "beta", "Beta Doctor", UserRole.DOCTOR, true);
        User nurse = user(2, "nurse", "Nurse", UserRole.NURSE, false);
        User alpha = user(3, "alpha", "Alpha Head", UserRole.HEAD_OF_DEPARTMENT, false);
        when(users.findAllById(any())).thenReturn(List.of(beta, nurse, alpha));
        var service = service(directory());
        var doctors = service.doctors(new HandoverService.Actor(1, "DOCTOR"), department);
        assertEquals(1, doctors.size());
        assertEquals(3L, doctors.getFirst().userId());
    }

    private HandoverDirectoryService service(StubHandoverPrescriptionDirectory directory) {
        return new HandoverDirectoryService(core, jdbc, users, () -> directory);
    }

    private static StubHandoverPrescriptionDirectory directory() {
        return new StubHandoverPrescriptionDirectory();
    }

    private static User user(long id, String login, String fullName, UserRole role, boolean deleted) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(id);
        when(user.getLogin()).thenReturn(login);
        when(user.getFullName()).thenReturn(fullName);
        when(user.getRole()).thenReturn(role);
        when(user.getDeleted()).thenReturn(deleted);
        return user;
    }
}