package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.*;

import com.superhumans.handovercontract.HandoverEpisodeReader;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfSystemProperty(named = "handover.postgres.tests", matches = "true")
class HandoverRecipientPostgresTest {
    @Test
    void noShowReassignmentEpochsRaceAndImmutableEvidenceOnPostgres() throws Exception {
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
        UUID department = UUID.randomUUID();
        UUID listId = UUID.randomUUID();
        var lists = new StubHandoverPrescriptionDirectory().add(listId, 900001, 19, "Saved", 1);
        var core = new HandoverService(jdbc, tx, clock, new ManualHandoverSourceGuard(jdbc, () -> lists), () -> lists, HandoverAuditFixture.silent());
        var clinical = new HandoverClinicalService(core, jdbc, clock, () -> lists, HandoverAuditFixture.silent());
        var users = mock(HandoverUserContext.class);
        var recipients = new HandoverRecipientService(core, jdbc, tx, users, HandoverAuditFixture.silent());
        jdbc.update("INSERT INTO handover_departments (department_id, name, mis_department_id, updated_at, updated_by) "
                + "VALUES (?, 'Синтетичне відділення', 19, ?, 1)", department, java.sql.Timestamp.from(clock.instant()));
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, manages_assignments) "
                + "VALUES (?, 1, TRUE), (?, 2, FALSE), (?, 3, TRUE), (?, 4, FALSE)", department, department, department, department);
        var outgoing = new HandoverService.Actor(1, "DOCTOR");
        var incoming = new HandoverService.Actor(2, "DOCTOR");
        var head = new HandoverService.Actor(3, "HEAD_OF_DEPARTMENT");
        var replacement = new HandoverService.Actor(4, "DOCTOR");
        var state = core.create(outgoing, department, LocalDate.of(2026, 11, 27), 1, 2);
        state = core.execute(outgoing, state.id(), command(state, "EDIT"));
        state = clinical.putCard(outgoing, state.id(), new HandoverClinicalService.CardInput(mutation(state), listId,
                "Synthetic manual inclusion", HandoverClinicalContent.FIELDS.stream()
                .collect(Collectors.toMap(key -> key, key -> "Синтетичні дані / не застосовується."))));
        state = clinical.attest(outgoing, state.id(), new HandoverClinicalService.Attest(
                mutation(state), "Manual reserve", "Synthetic manual review", true));
        state = core.execute(outgoing, state.id(), command(state, "READY"));
        state = core.execute(outgoing, state.id(), command(state, "SUBMIT"));
        UUID source = clinical.source(incoming, state.id(), 1).id();
        var card = clinical.cards(incoming, state.id(), 1).getFirst();
        state = clinical.review(incoming, state.id(), card.id(), mutation(state), true);
        state = clinical.acknowledge(incoming, state.id(), mutation(state));
        state = recipients.noShow(outgoing, state.id(), new HandoverRecipientService.NoShow(mutation(state), "Synthetic no-show"));
        var noShow = state;
        assertEquals("HANDOVER_RECIPIENT_UNRESOLVED", assertThrows(HandoverFailure.class,
                () -> core.execute(incoming, noShow.id(), command(noShow, "ACCEPT"))).code());

        var assign = new HandoverRecipientService.Assign(mutation(state), 4, "Explicit temporary responsibility");
        JdbcTemplate broken = spy(jdbc);
        doThrow(new IllegalStateException("Synthetic mandatory assignment history failure")).when(broken)
                .update(startsWith("INSERT INTO handover_recipient_assignments"), any(Object[].class));
        var brokenCore = new HandoverService(broken, tx, clock, new ManualHandoverSourceGuard(broken, () -> lists), () -> lists, HandoverAuditFixture.silent());
        var failing = new HandoverRecipientService(brokenCore, broken, tx, users, HandoverAuditFixture.silent());
        assertThrows(IllegalStateException.class, () -> failing.assign(head, noShow.id(), assign));
        assertTrue(core.get(head, state.id()).noShow());
        assertEquals(0, core.get(head, state.id()).assignmentEpoch());
        state = recipients.assign(head, state.id(), assign);
        assertEquals(state, recipients.assign(head, state.id(), assign));
        assertEquals(4, core.get(head, state.id()).incomingDoctorId());
        assertEquals(2, core.get(head, state.id()).originalIncomingDoctorId());
        assertEquals(source, clinical.source(replacement, state.id(), 1).id());
        assertEquals(card.id(), clinical.cards(replacement, state.id(), 1).getFirst().id());
        assertFalse(clinical.cards(replacement, state.id(), 1).getFirst().reviewed());
        state = clinical.review(replacement, state.id(), card.id(), mutation(state), true);
        state = clinical.acknowledge(replacement, state.id(), mutation(state));

        var raceState = state;
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> accept = () -> {
            start.await(30, TimeUnit.SECONDS);
            try {
                core.execute(replacement, raceState.id(), command(raceState, "ACCEPT"));
                return 200;
            } catch (HandoverFailure conflict) {
                return conflict.status();
            }
        };
        Callable<Integer> reassign = () -> {
            start.await(30, TimeUnit.SECONDS);
            try {
                recipients.assign(head, raceState.id(), new HandoverRecipientService.Assign(
                        mutation(raceState), 2, "Concurrent responsibility change"));
                return 200;
            } catch (HandoverFailure conflict) {
                return conflict.status();
            }
        };
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(accept);
            var second = executor.submit(reassign);
            start.countDown();
            assertEquals(Set.of(200, 409), Set.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS)));
        }
        var afterRace = core.get(head, state.id());
        if (!"COMPLETED".equals(afterRace.handover().status())) {
            state = afterRace.handover();
            assertEquals(2, afterRace.assignmentEpoch());
            assertFalse(clinical.cards(incoming, state.id(), 1).getFirst().reviewed());
            var staleProgress = state;
            assertEquals(422, assertThrows(HandoverFailure.class,
                    () -> core.execute(incoming, staleProgress.id(), command(staleProgress, "ACCEPT"))).status());
            state = clinical.review(incoming, state.id(), card.id(), mutation(state), true);
            state = clinical.acknowledge(incoming, state.id(), mutation(state));
            state = core.execute(incoming, state.id(), command(state, "ACCEPT"));
        }
        assertEquals("COMPLETED", core.get(head, state.id()).handover().status());
        var queries = new HandoverQueryService(core, jdbc, tx, Clock.fixed(Instant.parse("2026-11-27T07:00:00Z"), ZoneOffset.UTC));
        assertFalse(queries.progress(head, state.id()).dataFreshness().status().equals("CURRENT"));
        // A separate incoming date can have a draft even after this instance is completed.
        var currentDate = queries.current(head, department);
        assertTrue(currentDate.isPresent());
        var exception = recipients.exceptions(head, state.id(), 0, 20).items().getFirst();
        assertNotNull(exception.resolvedByAssignment());
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "UPDATE handover_no_show_events SET expected_doctor_id = 99 WHERE id = ?", exception.id()));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "DELETE FROM handover_recipient_assignments WHERE id = ?", exception.resolvedByAssignment()));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM handover_source_acknowledgements s "
                + "LEFT JOIN handover_recipient_source_acks n ON n.id = s.id WHERE n.id IS NULL", Integer.class));
    }

    private HandoverClinicalService.Mutation mutation(HandoverService.Result value) {
        return new HandoverClinicalService.Mutation(UUID.randomUUID(), value.version(), value.revision());
    }

    private HandoverService.Command command(HandoverService.Result value, String action) {
        return new HandoverService.Command(UUID.randomUUID(), value.version(), value.revision(), action,
                "Synthetic nonempty handover", false, true, false, "Synthetic reason");
    }
}
