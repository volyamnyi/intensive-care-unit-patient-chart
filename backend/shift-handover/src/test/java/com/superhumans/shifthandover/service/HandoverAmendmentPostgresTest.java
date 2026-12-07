package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfSystemProperty(named = "handover.postgres.tests", matches = "true")
class HandoverAmendmentPostgresTest {
    @Test
    void immutableAmendmentWithReassignmentConcurrentAcknowledgementAndUnchangedParent() throws Exception {
        String url = System.getProperty("handover.postgres.url", "");
        assertTrue(url.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/it_handover_[a-zA-Z0-9_]+"));
        var ds = new DriverManagerDataSource(url, "postgres", "");
        var migration = new SpringLiquibase();
        migration.setDataSource(ds);
        migration.setChangeLog("classpath:/db/handover/db.changelog-master.yaml");
        migration.afterPropertiesSet();
        migration.afterPropertiesSet();
        var jdbc = new JdbcTemplate(ds);
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        Clock clock = Clock.systemUTC();
        var core = new HandoverService(jdbc, tx, clock, new ManualHandoverSourceGuard(jdbc), HandoverAuditFixture.silent());
        var clinical = new HandoverClinicalService(core, jdbc, clock, () -> null, HandoverAuditFixture.silent());
        var users = mock(HandoverUserContext.class);
        var service = new HandoverAmendmentService(core, jdbc, tx, clock, users, HandoverAuditFixture.silent());
        UUID department = UUID.randomUUID();
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, manages_assignments) "
                + "VALUES (?, 1, TRUE), (?, 2, FALSE), (?, 3, TRUE), (?, 4, FALSE)",
                department, department, department, department);
        var outgoing = new HandoverService.Actor(1, "DOCTOR");
        var incoming = new HandoverService.Actor(2, "DOCTOR");
        var head = new HandoverService.Actor(3, "HEAD_OF_DEPARTMENT");
        var replacement = new HandoverService.Actor(4, "DOCTOR");
        var parent = core.create(outgoing, department, LocalDate.of(2026, 11, 27), 1, 2);
        parent = primary(core, parent, outgoing, "EDIT");
        parent = clinical.attest(outgoing, parent.id(), new HandoverClinicalService.Attest(
                new HandoverClinicalService.Mutation(UUID.randomUUID(), parent.version(), 1), "Synthetic reserve", "Manual test review", true));
        parent = primary(core, parent, outgoing, "READY");
        parent = primary(core, parent, outgoing, "SUBMIT");
        parent = clinical.acknowledge(incoming, parent.id(),
                new HandoverClinicalService.Mutation(UUID.randomUUID(), parent.version(), 1));
        parent = primary(core, parent, incoming, "ACCEPT");
        var acceptedParent = parent;
        var acceptedRevision = core.revision(incoming, parent.id(), 1);
        var acceptedAt = jdbc.queryForObject("SELECT accepted_at FROM handovers WHERE id = ?", java.sql.Timestamp.class, parent.id());
        var create = new HandoverAmendmentService.Create(UUID.randomUUID(), parent.version(), 1, "Synthetic correction", "Late synthetic data");
        var amendment = service.create(outgoing, parent.id(), create);
        assertEquals(amendment, service.create(outgoing, parent.id(), create));
        amendment = service.edit(outgoing, parent.id(), amendment.id(), new HandoverAmendmentService.Edit(
                UUID.randomUUID(), amendment.version(), "Уточнені синтетичні дані", "Уточнення"));
        amendment = service.submit(outgoing, parent.id(), amendment.id(),
                new HandoverAmendmentService.Action(UUID.randomUUID(), amendment.version()));
        UUID amendmentId = amendment.id();
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "UPDATE handover_amendments SET content = 'rewrite' WHERE id = ?", amendmentId));
        amendment = service.assign(head, parent.id(), amendment.id(),
                new HandoverAmendmentService.Assign(UUID.randomUUID(), amendment.version(), 4, "Primary recipient unavailable"));
        var assigned = amendment;
        assertEquals(403, assertThrows(HandoverFailure.class, () -> service.acknowledge(incoming, acceptedParent.id(),
                amendmentId, new HandoverAmendmentService.Action(UUID.randomUUID(), assigned.version()))).status());
        JdbcTemplate broken = spy(jdbc);
        doThrow(new IllegalStateException("Synthetic mandatory journal failure")).when(broken)
                .update(startsWith("INSERT INTO handover_amendment_commands"), any(Object[].class));
        var failingCore = new HandoverService(broken, tx, clock, new ManualHandoverSourceGuard(broken), HandoverAuditFixture.silent());
        var failing = new HandoverAmendmentService(failingCore, broken, tx, clock, users, HandoverAuditFixture.silent());
        assertThrows(IllegalStateException.class, () -> failing.acknowledge(replacement, acceptedParent.id(),
                amendmentId, new HandoverAmendmentService.Action(UUID.randomUUID(), assigned.version())));
        assertEquals("SUBMITTED", service.get(head, acceptedParent.id(), amendmentId).status());
        assertNull(service.get(head, acceptedParent.id(), amendmentId).acknowledgedAt());
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> acknowledge = () -> {
            start.await(30, TimeUnit.SECONDS);
            try {
                service.acknowledge(replacement, acceptedParent.id(), amendmentId,
                        new HandoverAmendmentService.Action(UUID.randomUUID(), assigned.version()));
                return 200;
            } catch (HandoverFailure conflict) {
                return conflict.status();
            }
        };
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(acknowledge);
            var second = executor.submit(acknowledge);
            start.countDown();
            assertEquals(Set.of(200, 409), Set.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS)));
        }
        var evidence = service.get(head, parent.id(), amendmentId);
        assertEquals("ACKNOWLEDGED", evidence.status());
        assertEquals(4L, evidence.acknowledgedBy());
        assertEquals(parent, core.get(incoming, parent.id()).handover());
        assertEquals(acceptedRevision, core.revision(incoming, parent.id(), 1));
        assertEquals(acceptedAt, jdbc.queryForObject("SELECT accepted_at FROM handovers WHERE id = ?",
                java.sql.Timestamp.class, parent.id()));
        assertEquals(5, jdbc.queryForObject("SELECT COUNT(*) FROM handover_amendment_history WHERE amendment_id = ?",
                Integer.class, amendmentId));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "UPDATE handover_amendments SET responsible_doctor_id = 2 WHERE id = ?", amendmentId));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "DELETE FROM handover_amendment_history WHERE amendment_id = ?", amendmentId));
        verify(users).requireDoctor(4);
    }

    private HandoverService.Result primary(HandoverService core, HandoverService.Result parent,
            HandoverService.Actor actor, String operation) {
        return core.execute(actor, parent.id(), new HandoverService.Command(UUID.randomUUID(), parent.version(),
                1, operation, "Synthetic empty handover", true, true, false, ""));
    }
}

