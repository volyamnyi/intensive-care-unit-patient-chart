package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;

import com.superhumans.handovercontract.HandoverDepartmentReader;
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

/** No department registry is invented; options come from real episode/handover ids only. */
class HandoverDepartmentServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-27T06:00:00Z");
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private final UUID departmentA = UUID.randomUUID();
    private final UUID departmentB = UUID.randomUUID();
    private final UUID episodesOnly = UUID.randomUUID();
    private final UUID handoverOnly = UUID.randomUUID();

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
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, active, manages_assignments) "
                + "VALUES (?, 1, TRUE, TRUE), (?, 2, TRUE, FALSE)", departmentA, departmentB);
        UUID handover = UUID.randomUUID();
        jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, incoming_doctor_id, "
                        + "revision, version, status, created_at) VALUES (?, ?, ?, 1, 2, 1, 0, 'DRAFT', ?)",
                handover, departmentA, LocalDate.of(2026, 11, 26), Timestamp.from(NOW));
        jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues) "
                + "VALUES (?, 1, 'Synthetic', TRUE)", handover);
        jdbc.update("INSERT INTO handovers (id, department_id, incoming_date, outgoing_doctor_id, incoming_doctor_id, "
                        + "revision, version, status, created_at) VALUES (?, ?, ?, 1, 2, 1, 0, 'DRAFT', ?)",
                UUID.randomUUID(), handoverOnly, LocalDate.of(2026, 11, 25), Timestamp.from(NOW));
        jdbc.update("INSERT INTO handover_revisions (handover_id, revision, summary, no_issues) "
                + "SELECT id, 1, 'Synthetic', TRUE FROM handovers WHERE department_id = ?", handoverOnly);
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void clinicianSeesOnlyOwnDepartmentWithKnownActiveEpisodeCount() {
        var service = service(List.of(new HandoverDepartmentReader.Department(departmentA, 2),
                new HandoverDepartmentReader.Department(departmentB, 0),
                new HandoverDepartmentReader.Department(episodesOnly, 5)));
        var options = service.list(new HandoverService.Actor(1, "DOCTOR"));
        assertEquals(1, options.size());
        assertEquals(departmentA, options.getFirst().id());
        assertTrue(options.getFirst().member());
        assertTrue(options.getFirst().managesAssignments());
        assertEquals(2L, options.getFirst().activeEpisodes());
        assertEquals(LocalDate.of(2026, 11, 26), options.getFirst().lastHandoverDate());
        assertEquals(1, service.list(new HandoverService.Actor(2, "DOCTOR")).size());
        assertTrue(service.list(new HandoverService.Actor(99, "DOCTOR")).isEmpty());
    }

    @Test
    void administratorSeesEveryKnownIdWithoutInventingCountsForHandoverOnlyDepartments() {
        var service = service(List.of(new HandoverDepartmentReader.Department(departmentA, 2),
                new HandoverDepartmentReader.Department(departmentB, 0),
                new HandoverDepartmentReader.Department(episodesOnly, 5)));
        var options = service.list(new HandoverService.Actor(10, "ADMINISTRATOR"));
        assertEquals(4, options.size());
        var byId = new java.util.HashMap<UUID, HandoverDepartmentService.Option>();
        options.forEach(option -> byId.put(option.id(), option));
        assertEquals(2L, byId.get(departmentA).activeEpisodes());
        assertFalse(byId.get(departmentA).member());
        assertEquals(5L, byId.get(episodesOnly).activeEpisodes());
        assertEquals(handoverOnly, options.stream()
                .filter(option -> option.id().equals(handoverOnly)).findFirst().orElseThrow().id());
        assertNull(byId.get(handoverOnly).activeEpisodes());
        assertEquals(LocalDate.of(2026, 11, 25), byId.get(handoverOnly).lastHandoverDate());
    }

    @Test
    void missingEpisodeDirectoryStillListsConfiguredDepartmentsWithoutInventingCounts() {
        var service = new HandoverDepartmentService(jdbc, () -> null);
        var doctor = service.list(new HandoverService.Actor(1, "DOCTOR"));
        assertEquals(1, doctor.size());
        assertNull(doctor.getFirst().activeEpisodes());
        assertTrue(service.list(new HandoverService.Actor(10, "ADMINISTRATOR")).stream()
                .allMatch(option -> option.activeEpisodes() == null));
    }

    @Test
    void labelsAreAdminManagedAndNeverExposeTheRawId() {
        var clock = java.time.Clock.fixed(java.time.Instant.parse("2026-11-28T06:00:00Z"), java.time.ZoneOffset.UTC);
        var service = new HandoverDepartmentService(jdbc, () -> null, clock);
        var renamed = service.rename(new HandoverService.Actor(10, "ADMINISTRATOR"), departmentA,
                new HandoverDepartmentService.NameInput("ICU (Інтенсивна терапія)", "Хірургія"));
        assertEquals("ICU (Інтенсивна терапія)", renamed.name());
        assertEquals("Хірургія", renamed.parentName());
        var option = service.list(new HandoverService.Actor(1, "DOCTOR")).getFirst();
        assertEquals("ICU (Інтенсивна терапія)", option.name());
        assertEquals("Хірургія", option.parentName());
        assertNotEquals(departmentA.toString(), option.name());
        assertEquals(403, assertThrows(HandoverFailure.class, () -> service.rename(
                new HandoverService.Actor(1, "DOCTOR"), departmentA,
                new HandoverDepartmentService.NameInput("Самопризначення", null))).status());
        assertEquals(400, assertThrows(HandoverFailure.class, () -> service.rename(
                new HandoverService.Actor(10, "ADMINISTRATOR"), departmentA,
                new HandoverDepartmentService.NameInput("  ", null))).status());
        jdbc.update("DELETE FROM handover_departments WHERE department_id = ?", departmentA);
        assertEquals(HandoverDepartmentService.UNNAMED,
                service.list(new HandoverService.Actor(1, "DOCTOR")).getFirst().name());
    }

    private HandoverDepartmentService service(List<HandoverDepartmentReader.Department> departments) {
        HandoverDepartmentReader reader = () -> departments;
        return new HandoverDepartmentService(jdbc, () -> reader);
    }
}