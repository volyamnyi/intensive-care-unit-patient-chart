package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.superhumans.entity.core.User;
import com.superhumans.entity.core.UserRole;
import com.superhumans.handovercontract.HandoverEpisodeDirectory;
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
        core = new HandoverService(jdbc, tx, java.time.Clock.systemUTC(), (id, revision, operation, actorId) -> {});
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active, manages_assignments) "
                        + "VALUES (?, 1, TRUE, TRUE), (?, 2, TRUE, TRUE), (?, 3, TRUE, FALSE), (?, 4, TRUE, TRUE)",
                department, department, department, otherDepartment);
        users = mock(UserRepository.class);
        User beta = user(1, "beta", "Beta Doctor", UserRole.DOCTOR, false);
        User nurse = user(2, "nurse", "Nurse", UserRole.NURSE, false);
        User alpha = user(3, "alpha", "Alpha Head", UserRole.HEAD_OF_DEPARTMENT, false);
        User other = user(4, "other", "Other Doctor", UserRole.DOCTOR, false);
        when(users.findAllById(any())).thenReturn(List.of(beta, nurse, alpha, other));
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void doctorGetsOnlyClinicalMembersOfOwnDepartmentInStableOrder() {
        var service = service(List.of(episode(900002, "2"), episode(900001, "1")));
        var doctors = service.doctors(new HandoverService.Actor(1, "DOCTOR"), department);
        assertEquals(List.of("Alpha Head", "Beta Doctor"), doctors.stream()
                .map(HandoverDirectoryService.Doctor::fullName).toList());
        assertEquals(3L, doctors.getFirst().userId());
        assertEquals(2, service.episodes(new HandoverService.Actor(1, "DOCTOR"), department).size());
        verify(users).findAllById(any());
    }

    @Test
    void episodesAreActiveOnlyAndSortedByPatientThenId() {
        var service = service(List.of(episode(900002, "2"), episode(900001, "1")));
        var episodes = service.episodes(new HandoverService.Actor(1, "DOCTOR"), department);
        assertEquals(List.of(900001L, 900002L), episodes.stream()
                .map(HandoverDirectoryService.Episode::patientId).toList());
        assertEquals("ACTIVE", episodes.getFirst().status());
        assertEquals(1, episodes.getFirst().version());
    }

    @Test
    void outsiderAndForeignDepartmentAreNotFoundButAdministratorHasAccess() {
        var service = service(List.of(episode(900001, "1")));
        assertEquals(404, assertThrows(HandoverFailure.class, () -> service.doctors(
                new HandoverService.Actor(99, "DOCTOR"), department)).status());
        assertEquals(404, assertThrows(HandoverFailure.class, () -> service.episodes(
                new HandoverService.Actor(99, "DOCTOR"), department)).status());
        assertEquals(2, service.doctors(new HandoverService.Actor(10, "ADMINISTRATOR"), department).size());
        assertEquals(1, service.episodes(new HandoverService.Actor(10, "ADMINISTRATOR"), department).size());
    }

    @Test
    void episodeDirectoryCarriesPatientNameForDisplayAfterTheNumber() {
        var service = service(List.of(new HandoverEpisodeDirectory.Episode(UUID.randomUUID(), 900001,
                "Петренко Іван", "Ward", "1", "ACTIVE", 1)));
        var episode = service.episodes(new HandoverService.Actor(1, "DOCTOR"), department).getFirst();
        assertEquals(900001L, episode.patientId());
        assertEquals("Петренко Іван", episode.patientName());
    }

    @Test
    void missingSourceOrEmptyMembershipReturnsNoInventedRows() {
        var noSource = new HandoverDirectoryService(core, jdbc, users, () -> null);
        assertEquals(503, assertThrows(HandoverFailure.class, () -> noSource.episodes(
                new HandoverService.Actor(1, "DOCTOR"), department)).status());
        jdbc.update("DELETE FROM handover_department_members WHERE department_id = ?", department);
        var service = service(List.of());
        assertTrue(service.doctors(new HandoverService.Actor(10, "ADMINISTRATOR"), UUID.randomUUID()).isEmpty());
    }

    @Test
    void deletedAndNonClinicalMembersAreExcluded() {
        User beta = user(1, "beta", "Beta Doctor", UserRole.DOCTOR, true);
        User nurse = user(2, "nurse", "Nurse", UserRole.NURSE, false);
        User alpha = user(3, "alpha", "Alpha Head", UserRole.HEAD_OF_DEPARTMENT, false);
        when(users.findAllById(any())).thenReturn(List.of(beta, nurse, alpha));
        var service = service(List.of());
        var doctors = service.doctors(new HandoverService.Actor(1, "DOCTOR"), department);
        assertEquals(1, doctors.size());
        assertEquals(3L, doctors.getFirst().userId());
    }

    private HandoverDirectoryService service(List<HandoverEpisodeDirectory.Episode> episodes) {
        HandoverEpisodeDirectory directory = departmentId -> episodes;
        return new HandoverDirectoryService(core, jdbc, users, () -> directory);
    }

    private static HandoverEpisodeDirectory.Episode episode(long patientId, String bed) {
        return new HandoverEpisodeDirectory.Episode(UUID.randomUUID(), patientId, "Ward", bed, "ACTIVE", 1);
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