package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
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

/** Personal duty facts: identity, the ±30 minute window, replay and explicit corrections. */
class HandoverDutyServiceTest {
    /** 2026-12-01T07:00:00Z is 09:00 Europe/Kyiv, so the owner-agreed window is open. */
    private static final Instant NOW = Instant.parse("2026-12-01T07:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final UUID department = UUID.randomUUID();
    private final HandoverService.Actor outgoing = new HandoverService.Actor(1, "DOCTOR");
    private final HandoverService.Actor incoming = new HandoverService.Actor(2, "DOCTOR");
    private final HandoverService.Actor replacement = new HandoverService.Actor(3, "DOCTOR");
    private final HandoverService.Actor hod = new HandoverService.Actor(7, "HEAD_OF_DEPARTMENT");
    private final HandoverService.Actor admin = new HandoverService.Actor(9, "ADMINISTRATOR");

    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private HandoverService core;
    private HandoverDutyService duty;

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
        core = new HandoverService(jdbc, tx, clock, (id, revision, operation, actorId) -> {});
        duty = new HandoverDutyService(core, jdbc, tx, clock);
        jdbc.update("INSERT INTO handover_department_members "
                        + "(department_id, user_id, active, manages_assignments) "
                        + "VALUES (?, 1, TRUE, TRUE), (?, 2, TRUE, FALSE), (?, 3, TRUE, FALSE)",
                department, department, department);
        jdbc.update("INSERT INTO handover_departments "
                        + "(department_id, name, parent_name, mis_department_id, updated_at, updated_by) "
                        + "VALUES (?, 'Хірургія', NULL, 19, ?, 1)",
                department, Timestamp.from(NOW));
        core.create(outgoing, department, TODAY, 1, 2);
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void onlyTheAssignedDoctorConfirmsAndIncomingNeedsOutgoingFirst() {
        assertEquals(403, failure(() -> duty.confirm(hod, department, TODAY,
                HandoverDutyService.OUTGOING, new HandoverDutyService.Confirm(UUID.randomUUID(), 0))).status());
        assertEquals(403, failure(() -> duty.confirm(admin, department, TODAY,
                HandoverDutyService.OUTGOING, new HandoverDutyService.Confirm(UUID.randomUUID(), 0))).status());
        assertEquals(403, failure(() -> duty.confirm(incoming, department, TODAY,
                HandoverDutyService.OUTGOING, new HandoverDutyService.Confirm(UUID.randomUUID(), 0))).status());
        var waiting = failure(() -> duty.confirm(incoming, department, TODAY,
                HandoverDutyService.INCOMING, new HandoverDutyService.Confirm(UUID.randomUUID(), 0)));
        assertEquals(422, waiting.status());
        assertEquals("DUTY_SUBMIT_REQUIRED", waiting.code());

        var sent = new HandoverDutyService.Confirm(UUID.randomUUID(), 0);
        var confirmed = duty.confirm(outgoing, department, TODAY, HandoverDutyService.OUTGOING, sent);
        assertEquals(1, confirmed.version());
        assertTrue(confirmed.active());
        assertEquals(1, confirmed.actorId());

        var replay = duty.confirm(outgoing, department, TODAY, HandoverDutyService.OUTGOING, sent);
        assertEquals(confirmed, replay);
        assertEquals(1, countEvents());
        var noOp = duty.confirm(outgoing, department, TODAY, HandoverDutyService.OUTGOING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 1));
        assertEquals(1, noOp.version());
        assertEquals(1, countEvents());
        assertEquals(409, failure(() -> duty.confirm(outgoing, department, TODAY,
                HandoverDutyService.OUTGOING, new HandoverDutyService.Confirm(sent.requestKey(), 1))).status());

        var accepted = duty.confirm(incoming, department, TODAY, HandoverDutyService.INCOMING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0));
        assertEquals(2, accepted.actorId());
        assertTrue(duty.personallyAccepted(incoming, department, NOW));
        assertFalse(duty.personallyAccepted(outgoing, department, NOW));
        assertFalse(duty.personallyAccepted(replacement, department, NOW));
    }

    @Test
    void confirmationWindowIsHalfOpenAtNine() {
        var early = new HandoverDutyService(core, jdbc, tx,
                Clock.fixed(Instant.parse("2026-12-01T06:29:59Z"), ZoneOffset.UTC));
        assertEquals(422, failure(() -> early.confirm(outgoing, department, TODAY,
                HandoverDutyService.OUTGOING, new HandoverDutyService.Confirm(UUID.randomUUID(), 0))).status());
        var late = new HandoverDutyService(core, jdbc, tx,
                Clock.fixed(Instant.parse("2026-12-01T07:30:00Z"), ZoneOffset.UTC));
        assertTrue(late.confirm(outgoing, department, TODAY, HandoverDutyService.OUTGOING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0)).active());
        var after = new HandoverDutyService(core, jdbc, tx,
                Clock.fixed(Instant.parse("2026-12-01T07:30:01Z"), ZoneOffset.UTC));
        assertEquals(422, failure(() -> after.confirm(incoming, department, TODAY,
                HandoverDutyService.INCOMING, new HandoverDutyService.Confirm(UUID.randomUUID(), 0))).status());
    }

    @Test
    void hodCancelsAndAdministratorCannot() {
        duty.confirm(outgoing, department, TODAY, HandoverDutyService.OUTGOING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0));
        duty.confirm(incoming, department, TODAY, HandoverDutyService.INCOMING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0));
        assertEquals(403, failure(() -> duty.correct(incoming, department, TODAY,
                HandoverDutyService.INCOMING, new HandoverDutyService.Correction(
                        UUID.randomUUID(), 1, "Спробую сам"))).status());
        assertEquals(403, failure(() -> duty.correct(admin, department, TODAY,
                HandoverDutyService.OUTGOING, new HandoverDutyService.Correction(
                        UUID.randomUUID(), 1, "Адміністративне скасування"))).status());
        var corrected = duty.correct(hod, department, TODAY, HandoverDutyService.INCOMING,
                new HandoverDutyService.Correction(UUID.randomUUID(), 1, "Підписано помилково"));
        assertFalse(corrected.active());
        assertEquals(2, corrected.version());
        assertEquals(7, corrected.correctedBy());
        assertEquals(2, corrected.actorId());
        assertEquals(3, countEvents());
        assertEquals(2, countEvents("CONFIRM"));
        assertEquals(1, countEvents("CORRECT"));
        assertEquals(403, failure(() -> duty.correct(admin, department, TODAY,
                HandoverDutyService.INCOMING, new HandoverDutyService.Correction(
                        UUID.randomUUID(), 2, "Повторно"))).status());
    }

    @Test
    void correctedOutgoingMustBeConfirmedAgainBeforeIncomingAccepts() {
        duty.confirm(outgoing, department, TODAY, HandoverDutyService.OUTGOING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0));
        duty.correct(hod, department, TODAY, HandoverDutyService.OUTGOING,
                new HandoverDutyService.Correction(UUID.randomUUID(), 1, "Помилка"));
        assertEquals(422, failure(() -> duty.confirm(incoming, department, TODAY,
                HandoverDutyService.INCOMING, new HandoverDutyService.Confirm(UUID.randomUUID(), 0))).status());
        var again = duty.confirm(outgoing, department, TODAY, HandoverDutyService.OUTGOING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 2));
        assertTrue(again.active());
        assertEquals(3, again.version());
        duty.confirm(incoming, department, TODAY, HandoverDutyService.INCOMING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0));
    }

    @Test
    void newAssigneeSupersedesAStaleSignatureButNeverSilently() {
        duty.confirm(outgoing, department, TODAY, HandoverDutyService.OUTGOING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0));
        duty.confirm(incoming, department, TODAY, HandoverDutyService.INCOMING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0));
        jdbc.update("UPDATE handovers SET current_incoming_doctor_id = 3, assignment_epoch = 1 "
                + "WHERE department_id = ? AND incoming_date = ?", department, TODAY);
        assertEquals(2, duty.state(department, TODAY, HandoverDutyService.INCOMING).actorId());
        var superseded = duty.confirm(replacement, department, TODAY, HandoverDutyService.INCOMING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 1));
        assertEquals(3, superseded.actorId());
        assertEquals(2, superseded.version());
        assertTrue(superseded.active());
        assertEquals(3, countEvents());
    }

    @Test
    void confirmationRequiresARealAssignmentAndKnownSide() {
        var other = UUID.randomUUID();
        assertEquals(404, failure(() -> duty.confirm(outgoing, other, TODAY,
                HandoverDutyService.OUTGOING, new HandoverDutyService.Confirm(UUID.randomUUID(), 0))).status());
        assertEquals(422, failure(() -> duty.confirm(outgoing, department, TODAY.minusDays(1),
                HandoverDutyService.OUTGOING, new HandoverDutyService.Confirm(UUID.randomUUID(), 0))).status());
        assertEquals(400, failure(() -> duty.confirm(outgoing, department, TODAY, "SIDE",
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0))).status());
        assertEquals(400, failure(() -> duty.correct(hod, department, TODAY,
                HandoverDutyService.OUTGOING, new HandoverDutyService.Correction(
                        UUID.randomUUID(), 0, " "))).status());
        assertEquals(0, countEvents());
    }

    @Test
    void testUsersMayConfirmOutsideTheWindow() {
        var testOutgoing = new HandoverDutyService(core, jdbc, tx,
                Clock.fixed(Instant.parse("2026-12-01T03:00:00Z"), ZoneOffset.UTC), id -> id == 1L);
        assertTrue(testOutgoing.confirm(outgoing, department, TODAY, HandoverDutyService.OUTGOING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0)).active());
        var blockedIncoming = new HandoverDutyService(core, jdbc, tx,
                Clock.fixed(Instant.parse("2026-12-01T03:00:00Z"), ZoneOffset.UTC), id -> false);
        assertEquals(422, failure(() -> blockedIncoming.confirm(incoming, department, TODAY,
                HandoverDutyService.INCOMING, new HandoverDutyService.Confirm(UUID.randomUUID(), 0))).status());
    }

    @Test
    void personallyAssignedDoctorConfirmsWithoutSeparateMembership() {
        jdbc.update("DELETE FROM handover_department_members WHERE department_id = ?", department);
        var confirmed = duty.confirm(outgoing, department, TODAY, HandoverDutyService.OUTGOING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0));
        assertTrue(confirmed.active());
        assertEquals(1, confirmed.actorId());
        var accepted = duty.confirm(incoming, department, TODAY, HandoverDutyService.INCOMING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0));
        assertTrue(accepted.active());
        assertEquals(2, accepted.actorId());
    }

    @Test
    void headOfDepartmentCreatesAndEnrollsAssignedDoctorsWithoutMembershipRows() {
        jdbc.update("DELETE FROM handover_department_members WHERE department_id = ?", department);
        assertTrue(core.departmentAccess(hod, department));
        var created = core.create(hod, department, TODAY.plusDays(1), 1, 2);
        assertEquals("DRAFT", created.status());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM handover_department_members "
                + "WHERE department_id = ? AND user_id IN (1, 2) AND active = TRUE", Integer.class, department));
    }

    private int countEvents() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM handover_duty_events", Integer.class);
    }

    private int countEvents(String type) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM handover_duty_events WHERE event_type = ?",
                Integer.class, type);
    }

    private static HandoverFailure failure(Runnable action) {
        return assertThrows(HandoverFailure.class, action::run);
    }
}