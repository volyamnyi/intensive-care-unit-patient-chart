package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Dedicated disposable local PostgreSQL only; never resolves production/env URLs. */
@EnabledIfSystemProperty(named = "handover.postgres.tests", matches = "true")
class HandoverPostgresTest {
    @Test
    void postgresMigrationReplayAndConcurrentAccept() throws Exception {
        String url = System.getProperty("handover.postgres.url", "");
        assertTrue(url.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/it_handover_[a-zA-Z0-9_]+"),
                "A dedicated local it_handover_* database is required");
        DriverManagerDataSource ds = new DriverManagerDataSource(url, "postgres", "");
        SpringLiquibase migration = new SpringLiquibase();
        migration.setDataSource(ds);
        migration.setChangeLog("classpath:/db/handover/db.changelog-master.yaml");
        migration.afterPropertiesSet();
        migration.afterPropertiesSet();
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        TransactionTemplate tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        HandoverService service = new HandoverService(jdbc, tx, Clock.systemUTC(), (id, revision, operation, actorId) -> {}, HandoverAuditFixture.silent());
        UUID department = UUID.randomUUID();
        HandoverUserContext users = mock(HandoverUserContext.class);
        when(users.requireUserRole(anyLong(), anySet())).thenAnswer(call -> (long) call.getArgument(0) == 10L
                ? "ADMINISTRATOR" : "DOCTOR");
        Clock clock = Clock.systemUTC();
        var legacyGrants = new AdministrativeGrantService(jdbc, tx, clock);
        var authority = new HandoverAuthorityService(jdbc, tx, clock, users, legacyGrants, HandoverAuditFixture.silent());
        var admin = new HandoverService.Actor(10, "ADMINISTRATOR");
        authority.changeMember(admin, department, 1,
                new HandoverAuthorityService.MemberChange(UUID.randomUUID(), -1, true, true, "Synthetic assigner"));
        authority.changeMember(admin, department, 2,
                new HandoverAuthorityService.MemberChange(UUID.randomUUID(), -1, true, false, "Synthetic incoming"));
        var outgoing = new HandoverService.Actor(1, "DOCTOR");
        var incoming = new HandoverService.Actor(2, "DOCTOR");
        var current = service.create(outgoing, department, LocalDate.of(2026, 11, 27), 1, 2);
        for (String action : new String[] {"EDIT", "READY"}) {
            current = service.execute(outgoing, current.id(), new HandoverService.Command(UUID.randomUUID(),
                    current.version(), current.revision(), action, "Synthetic empty handover", true, true, false, ""));
        }
        var ready = current;
        var submit = new HandoverService.Command(UUID.randomUUID(), ready.version(), ready.revision(),
                "SUBMIT", null, false, false, false, null);
        JdbcTemplate broken = spy(jdbc);
        doThrow(new IllegalStateException("Synthetic mandatory audit failure")).when(broken)
                .update(startsWith("INSERT INTO handover_events"), any(Object[].class));
        HandoverService failing = new HandoverService(broken, tx, Clock.systemUTC(), (id, revision, operation, actorId) -> {}, HandoverAuditFixture.silent());
        assertThrows(IllegalStateException.class, () -> failing.execute(outgoing, ready.id(), submit));
        assertEquals(ready, service.get(outgoing, ready.id()).handover());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_confirmations WHERE handover_id = ?",
                Integer.class, ready.id()));
        current = service.execute(outgoing, ready.id(), submit);
        assertEquals(current, service.execute(outgoing, ready.id(), submit));
        var submitted = current;
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> accept = () -> {
            start.await();
            try {
                service.execute(incoming, submitted.id(), new HandoverService.Command(UUID.randomUUID(),
                        submitted.version(), submitted.revision(), "ACCEPT", null, false, true, false, null));
                return 200;
            } catch (HandoverFailure failure) {
                return failure.status();
            }
        };
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(accept);
            var second = executor.submit(accept);
            start.countDown();
            assertEquals(java.util.Set.of(200, 409), java.util.Set.of(first.get(), second.get()));
        }
        assertEquals("COMPLETED", service.get(incoming, submitted.id()).handover().status());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM handover_confirmations WHERE handover_id = ?",
                Integer.class, submitted.id()));
        assertEquals(66, jdbc.queryForObject("SELECT COUNT(*) FROM DATABASECHANGELOG", Integer.class));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "UPDATE handover_confirmations SET actor_id = 999 WHERE handover_id = ?", submitted.id()));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "DELETE FROM handover_events WHERE handover_id = ?", submitted.id()));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "UPDATE handover_revisions SET summary = 'rewrite' WHERE handover_id = ?", submitted.id()));

        var grantRequest = new HandoverAuthorityService.GrantCreate(UUID.randomUUID(), 10, department,
                clock.instant(), clock.instant().plusSeconds(3600), "Concurrent synthetic grant");
        CountDownLatch grantStart = new CountDownLatch(1);
        Callable<HandoverAuthorityService.Result> grant = () -> {
            grantStart.await();
            return authority.createGrant(admin, grantRequest);
        };
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(grant);
            var second = executor.submit(grant);
            grantStart.countDown();
            var result = first.get();
            assertEquals(result, second.get());
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM handover_administrative_grants "
                    + "WHERE user_id = 10 AND department_id = ?", Integer.class, department));
            authority.revokeGrant(admin, result.id(),
                    new HandoverAuthorityService.Revoke(UUID.randomUUID(), 0, "Revoke test grant"));
        }

        var deactivate = new HandoverAuthorityService.MemberChange(UUID.randomUUID(), 0, false, false, "Deactivate incoming");
        CountDownLatch memberStart = new CountDownLatch(1);
        Callable<HandoverAuthorityService.Result> changeMember = () -> {
            memberStart.await();
            return authority.changeMember(admin, department, 2, deactivate);
        };
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(changeMember);
            var second = executor.submit(changeMember);
            memberStart.countDown();
            assertEquals(first.get(), second.get());
        }
        assertFalse(authority.membership(admin, department, 2).active());
        // Assignment remains authoritative even when the separate membership row is gone.
        assertEquals(submitted.id(), service.get(incoming, submitted.id()).handover().id());
        var duty = new HandoverDutyService(service, jdbc, tx, clock, id -> true,
                new HandoverAudit(new com.superhumans.audit.AuditEventFactory(),
                        new com.superhumans.audit.AuditOutboxJdbcStore("handover", ds,
                                new JdbcTransactionManager(ds),
                                new com.superhumans.audit.AuditEventSerializer(
                                        new tools.jackson.databind.ObjectMapper())),
                        clock));
        jdbc.update("INSERT INTO handover_departments (department_id, name, mis_department_id, updated_at, updated_by) "
                        + "VALUES (?, 'Синтетичне відділення', 19, ?, 1)",
                department, java.sql.Timestamp.from(clock.instant()));
        var dutyDate = LocalDate.of(2026, 11, 27);
        assertTrue(duty.confirm(outgoing, department, dutyDate, HandoverDutyService.OUTGOING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0)).active());
        assertTrue(duty.confirm(incoming, department, dutyDate, HandoverDutyService.INCOMING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0)).active());
        assertEquals(403, assertThrows(HandoverFailure.class, () -> duty.correct(admin, department, dutyDate,
                HandoverDutyService.OUTGOING, new HandoverDutyService.Correction(
                        UUID.randomUUID(), 1, "Administrator must not cancel"))).status());
        assertFalse(duty.correct(new HandoverService.Actor(3, "HEAD_OF_DEPARTMENT"), department, dutyDate,
                HandoverDutyService.OUTGOING, new HandoverDutyService.Correction(
                        UUID.randomUUID(), 1, "HOD cancels on PostgreSQL")).active());
        // Mandatory Audit v2: two personal signatures and the HOD correction are in the
        // module outbox, every row is a canonical duty action with a valid payload hash.
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM audit_outbox WHERE relay_status = 'PENDING'",
                Integer.class));
        assertEquals(java.util.Set.of("handover.duty.confirm", "handover.duty.correct"),
                new java.util.HashSet<>(jdbc.queryForList("SELECT payload->>'action' FROM audit_outbox",
                        String.class)));
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(DISTINCT payload->'relatedEntities'->0->>'entityId') "
                + "FROM audit_outbox", Integer.class));
        var claimed = new com.superhumans.audit.AuditOutboxJdbcStore("handover", ds,
                new JdbcTransactionManager(ds),
                new com.superhumans.audit.AuditEventSerializer(new tools.jackson.databind.ObjectMapper()))
                .claimBatch(10, 60);
        assertEquals(3, claimed.size());
        for (var row : claimed) {
            assertEquals(64, row.payloadHash().length());
        }
        int eventsBeforeBrokenAudit = jdbc.queryForObject("SELECT COUNT(*) FROM handover_duty_events", Integer.class);
        var brokenDuty = new HandoverDutyService(service, jdbc, tx, clock, id -> true,
                new HandoverAudit(new com.superhumans.audit.AuditEventFactory(),
                        event -> { throw new IllegalStateException("Synthetic mandatory audit failure"); }, clock));
        assertThrows(IllegalStateException.class, () -> brokenDuty.confirm(outgoing, department,
                LocalDate.of(2026, 11, 29), HandoverDutyService.OUTGOING,
                new HandoverDutyService.Confirm(UUID.randomUUID(), 0)));
        assertEquals(eventsBeforeBrokenAudit,
                jdbc.queryForObject("SELECT COUNT(*) FROM handover_duty_events", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_duty_confirmations "
                + "WHERE incoming_date = DATE '2026-11-29'", Integer.class));
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM audit_outbox", Integer.class));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM handover_membership_audit "
                + "WHERE department_id = ? AND user_id = 2", Integer.class, department));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "DELETE FROM handover_membership_audit WHERE department_id = ?", department));
    }
}
