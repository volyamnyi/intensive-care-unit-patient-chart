package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;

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
        HandoverService service = new HandoverService(jdbc, tx, Clock.systemUTC(), (id, revision, operation, actorId) -> {});
        UUID department = UUID.randomUUID();
        jdbc.update("INSERT INTO handover_department_members "
                + "(department_id, user_id, manages_assignments) VALUES (?, 1, TRUE), (?, 2, FALSE)",
                department, department);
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
        HandoverService failing = new HandoverService(broken, tx, Clock.systemUTC(), (id, revision, operation, actorId) -> {});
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
        assertEquals(8, jdbc.queryForObject("SELECT COUNT(*) FROM DATABASECHANGELOG", Integer.class));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "UPDATE handover_confirmations SET actor_id = 999 WHERE handover_id = ?", submitted.id()));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "DELETE FROM handover_events WHERE handover_id = ?", submitted.id()));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "UPDATE handover_revisions SET summary = 'rewrite' WHERE handover_id = ?", submitted.id()));
    }
}
