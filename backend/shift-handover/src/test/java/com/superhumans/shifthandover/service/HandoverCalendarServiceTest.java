package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import liquibase.integration.spring.SpringLiquibase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Hermetic calendar tests: date-key generation, manual assignment binding, duty-cell
 * projection and the guarantee that reads never write.
 */
class HandoverCalendarServiceTest {
    /** 2026-12-01T07:00:00Z is exactly 09:00 Europe/Kyiv (EET), the owner-agreed boundary. */
    private static final Instant NOW = Instant.parse("2026-12-01T07:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final UUID department = UUID.randomUUID();
    private final UUID unmapped = UUID.randomUUID();
    private final HandoverService.Actor outgoing = new HandoverService.Actor(1, "DOCTOR");
    private final HandoverService.Actor incoming = new HandoverService.Actor(2, "DOCTOR");
    private final HandoverService.Actor outsider = new HandoverService.Actor(99, "DOCTOR");

    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private HandoverService core;
    private HandoverDutyService duty;
    private HandoverCalendarService calendar;
    private HandoverService.Result current;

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
        tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        core = new HandoverService(jdbc, tx, clock, (id, revision, operation, actorId) -> {}, HandoverAuditFixture.silent());
        var queries = new HandoverQueryService(core, jdbc, tx, clock);
        duty = new HandoverDutyService(core, jdbc, tx, clock, id -> false,
                new HandoverAudit(new com.superhumans.audit.AuditEventFactory(), event -> {}, clock));
        calendar = new HandoverCalendarService(core, queries, jdbc, tx, clock, null, 3, 2);
        jdbc.update("INSERT INTO handover_department_members "
                        + "(department_id, user_id, active, manages_assignments) "
                        + "VALUES (?, 1, TRUE, TRUE), (?, 2, TRUE, FALSE)",
                department, department);
        jdbc.update("INSERT INTO handover_departments "
                        + "(department_id, name, parent_name, mis_department_id, updated_at, updated_by) "
                        + "VALUES (?, 'Хірургія', NULL, 19, ?, 1)",
                department, Timestamp.from(NOW));
        jdbc.update("INSERT INTO handover_departments "
                        + "(department_id, name, parent_name, mis_department_id, updated_at, updated_by) "
                        + "VALUES (?, 'Локальне відділення', NULL, NULL, ?, 1)",
                unmapped, Timestamp.from(NOW));
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void generationIsIdempotentAndCoversOnlyMappedRegisteredDepartments() {
        assertEquals(0, calendar.ensureRegisteredDepartment(unmapped));
        assertEquals(0, countDays(unmapped));
        assertEquals(6, calendar.refreshCalendar());
        assertEquals(6, countDays(department));
        assertEquals(0, countDays(unmapped));
        assertEquals(0, calendar.refreshCalendar());
        assertEquals(6, countDays(department));
        assertEquals(TODAY.minusDays(2), jdbc.queryForObject(
                "SELECT MIN(incoming_date) FROM handover_days WHERE department_id = ?",
                (rs, index) -> rs.getDate(1).toLocalDate(), department));
        assertEquals(TODAY.plusDays(3), jdbc.queryForObject(
                "SELECT MAX(incoming_date) FROM handover_days WHERE department_id = ?",
                (rs, index) -> rs.getDate(1).toLocalDate(), department));
    }

    @Test
    void handoverCreationSharesTheDayKeyAndCalendarReadsWithoutWriting() {
        assertEquals(6, calendar.refreshCalendar());
        current = core.create(outgoing, department, TODAY, 1, 2);
        assertEquals(1, countDays(department, TODAY));
        long before = countAllDays();

        var view = calendar.calendar(incoming, department, TODAY.minusDays(1), TODAY.plusDays(1));
        assertEquals(List.of(TODAY.minusDays(1), TODAY, TODAY.plusDays(1)),
                view.days().stream().map(HandoverCalendarService.Day::date).toList());
        assertEquals("Europe/Kyiv", view.zone());
        assertEquals(TODAY, view.currentDate());
        var empty = view.days().getFirst();
        assertNull(empty.handoverId());
        assertNotNull(empty.outgoing());
        assertNotNull(empty.incoming());
        assertEquals(0, empty.outgoing().assignedDoctorId());
        assertFalse(empty.outgoing().canConfirm());
        assertEquals(HandoverCalendarService.WINDOW_CLOSED, empty.outgoing().blockedReason());
        var day = view.days().get(1);
        assertEquals(current.id(), day.handoverId());
        assertEquals("DRAFT", day.status());
        assertEquals(1, day.outgoing().assignedDoctorId());
        assertEquals(2, day.incoming().assignedDoctorId());
        assertNull(day.outgoing().confirmedAt());
        assertFalse(day.outgoing().active());
        assertTrue(day.outgoing().canConfirm());
        assertNull(day.outgoing().blockedReason());
        assertFalse(day.incoming().canConfirm());
        assertEquals(HandoverCalendarService.AWAITING_OUTGOING, day.incoming().blockedReason());
        assertTrue(day.allowedActions().contains("REVIEW"));
        assertEquals(before, countAllDays());
    }

    @Test
    void accountsWithTestInTheirIdentityConfirmOutsideTheWindow() {
        current = core.create(outgoing, department, TODAY, 1, 2);
        jdbc.update("DELETE FROM handover_department_members WHERE department_id = ? AND user_id = 1", department);
        var nightClock = Clock.fixed(Instant.parse("2026-12-01T03:00:00Z"), ZoneOffset.UTC);
        var users = org.mockito.Mockito.mock(com.superhumans.repository.core.UserRepository.class);
        org.mockito.Mockito.when(users.findById(1L)).thenReturn(java.util.Optional.of(
                com.superhumans.entity.core.User.builder().id(1L).login("o.test_melnyk")
                        .fullName("Олег Тестовий").role(com.superhumans.entity.core.UserRole.DOCTOR).build()));
        var allowListed = new HandoverCalendarService(core, new HandoverQueryService(core, jdbc, tx, nightClock),
                jdbc, tx, nightClock, users, 3, 2);
        assertTrue(allowListed.calendar(outgoing, department, TODAY, TODAY)
                .days().getFirst().outgoing().canConfirm());

        var ordinary = new HandoverCalendarService(core, new HandoverQueryService(core, jdbc, tx, nightClock),
                jdbc, tx, nightClock, null, 3, 2);
        assertFalse(ordinary.calendar(outgoing, department, TODAY, TODAY)
                .days().getFirst().outgoing().canConfirm());
    }

    @Test
    void dutyConfirmationIsVisibleToRecipientAndOnlyRecipientMayConfirmNext() {
        current = core.create(outgoing, department, TODAY, 1, 2);
        var confirmed = duty.confirm(outgoing, department, TODAY, HandoverDutyService.OUTGOING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0));
        assertEquals(1, confirmed.version());
        assertTrue(confirmed.active());

        var recipientView = calendar.calendar(incoming, department, TODAY, TODAY);
        var day = recipientView.days().getFirst();
        assertEquals(1, day.outgoing().confirmedActorId());
        assertNotNull(day.outgoing().confirmedAt());
        assertTrue(day.outgoing().active());
        assertEquals(1, day.outgoing().version());
        assertFalse(day.outgoing().canConfirm());
        assertEquals(HandoverCalendarService.ALREADY_CONFIRMED, day.outgoing().blockedReason());
        assertNull(day.incoming().confirmedAt());
        assertTrue(day.incoming().canConfirm());

        var authorView = calendar.calendar(outgoing, department, TODAY, TODAY);
        assertFalse(authorView.days().getFirst().incoming().canConfirm());
        assertEquals(HandoverCalendarService.SAME_ACTOR_OTHER_SIDE,
                authorView.days().getFirst().incoming().blockedReason());
        assertEquals(404, failure(() -> calendar.calendar(outsider, department, TODAY, TODAY)).status());
    }

    @Test
    void correctedDutyStopsBlockingTheNewAssigneeInTheCalendar() {
        current = core.create(outgoing, department, TODAY, 1, 2);
        duty.confirm(outgoing, department, TODAY, HandoverDutyService.OUTGOING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0));
        var hod = new HandoverService.Actor(7, "HEAD_OF_DEPARTMENT");
        duty.correct(hod, department, TODAY, HandoverDutyService.OUTGOING,
                new HandoverDutyService.Correction(UUID.randomUUID(), 1, "Помилковий підпис"));

        var day = calendar.calendar(outgoing, department, TODAY, TODAY).days().getFirst();
        assertFalse(day.outgoing().active());
        assertEquals(2, day.outgoing().version());
        assertTrue(day.outgoing().canConfirm());
        assertNull(day.outgoing().blockedReason());
    }

    @Test
    void calendarRejectsInvalidRangesAndUnknownDepartments() {
        assertEquals(400, failure(() -> calendar.calendar(incoming, department, TODAY, TODAY.minusDays(1))).status());
        assertEquals(400, failure(() -> calendar.calendar(incoming, department, TODAY, TODAY.plusDays(62))).status());
        assertEquals(400, failure(() -> calendar.calendar(incoming, department, null, TODAY)).status());
        assertEquals(404, failure(() -> calendar.calendar(incoming, unmapped, TODAY, TODAY)).status());
        assertEquals(404, failure(() -> calendar.calendar(outsider, department, TODAY, TODAY)).status());
        assertEquals(0, countAllDays());
    }

    private int countDays(UUID departmentId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM handover_days WHERE department_id = ?",
                Integer.class, departmentId);
    }

    private int countDays(UUID departmentId, LocalDate date) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM handover_days "
                + "WHERE department_id = ? AND incoming_date = ?", Integer.class, departmentId, date);
    }

    private long countAllDays() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM handover_days", Long.class);
    }

    private static HandoverFailure failure(Runnable action) {
        return assertThrows(HandoverFailure.class, action::run);
    }
}