package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;

import com.superhumans.handovercontract.HandoverEpisodeReader;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Real manual source guard and immutable PostgreSQL snapshots; no real patient/MIS access. */
@EnabledIfSystemProperty(named = "handover.postgres.tests", matches = "true")
class HandoverManualPostgresTest {
    @Test
    void manualClinicalLifecycleWithRequiredReviewsSourceChangeAndNewRevision() throws Exception {
        String url = System.getProperty("handover.postgres.url", "");
        assertTrue(url.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/it_handover_[a-zA-Z0-9_]+"));
        DriverManagerDataSource ds = new DriverManagerDataSource(url, "postgres", "");
        SpringLiquibase migration = new SpringLiquibase();
        migration.setDataSource(ds);
        migration.setChangeLog("classpath:/db/handover/db.changelog-master.yaml");
        migration.afterPropertiesSet();
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        Clock clock = Clock.systemUTC();
        UUID department = UUID.randomUUID();
        UUID episodeId = UUID.randomUUID();
        UUID hospitalization = UUID.randomUUID();
        var episode = new AtomicReference<>(new HandoverEpisodeReader.Episode(
                episodeId, 900001, department, hospitalization, 1, "ACTIVE", "Demo", "1"));
        HandoverEpisodeReader reader = id -> id.equals(episodeId) ? Optional.of(episode.get()) : Optional.empty();
        var guard = new ManualHandoverSourceGuard(jdbc, () -> reader);
        var core = new HandoverService(jdbc, tx, clock, guard);
        var clinical = new HandoverClinicalService(core, jdbc, clock, () -> reader);
        jdbc.update("INSERT INTO handover_department_members (department_id, user_id, manages_assignments) "
                + "VALUES (?, 1, TRUE), (?, 2, FALSE)", department, department);
        var outgoing = new HandoverService.Actor(1, "DOCTOR");
        var incoming = new HandoverService.Actor(2, "DOCTOR");
        var state = core.create(outgoing, department, LocalDate.of(2026, 11, 27), 1, 2);
        state = core.execute(outgoing, state.id(), command(state, "EDIT"));
        var content = HandoverClinicalContent.FIELDS.stream()
                .collect(Collectors.toMap(key -> key, key -> "Синтетичні дані / не застосовується."));
        state = clinical.putCard(outgoing, state.id(),
                new HandoverClinicalService.CardInput(mutation(state), episodeId, "Ручне включення (тест)", content));
        state = clinical.attest(outgoing, state.id(), new HandoverClinicalService.Attest(
                mutation(state), "Недоступні автоматичні джерела (тест).", "Ручний огляд відділення (тест).", true));
        var source = clinical.source(outgoing, state.id(), 1);
        assertEquals("UNAVAILABLE", source.statisticsStatus());
        state = core.execute(outgoing, state.id(), command(state, "READY"));
        state = core.execute(outgoing, state.id(), command(state, "SUBMIT"));
        var card = clinical.cards(incoming, state.id(), 1).getFirst();
        state = clinical.review(incoming, state.id(), card.id(), mutation(state), true);
        state = clinical.acknowledge(incoming, state.id(), mutation(state));
        episode.set(new HandoverEpisodeReader.Episode(
                episodeId, 900001, department, hospitalization, 2, "ACTIVE", "Demo", "2"));
        var changed = state;
        assertEquals(409, assertThrows(HandoverFailure.class,
                () -> core.execute(incoming, changed.id(), command(changed, "ACCEPT"))).status());
        state = core.execute(incoming, state.id(), command(state, "RETURN"));
        assertEquals(2, state.revision());
        assertEquals(source.id(), clinical.source(incoming, state.id(), 1).id());
        assertFalse(clinical.cards(incoming, state.id(), 2).getFirst().reviewed());
        state = clinical.putCard(outgoing, state.id(),
                new HandoverClinicalService.CardInput(mutation(state), episodeId, "Повторна перевірка (тест)", content));
        state = clinical.attest(outgoing, state.id(), new HandoverClinicalService.Attest(
                mutation(state), "Ручний резерв (тест).", "Повторна перевірка відділення (тест).", true));
        state = core.execute(outgoing, state.id(), command(state, "READY"));
        state = core.execute(outgoing, state.id(), command(state, "SUBMIT"));
        var newCard = clinical.cards(incoming, state.id(), 2).getFirst();
        assertEquals("2", newCard.bed());
        state = clinical.review(incoming, state.id(), newCard.id(), mutation(state), true);
        var notAcknowledged = state;
        assertEquals("HANDOVER_MANUAL_ACK_REQUIRED", assertThrows(HandoverFailure.class,
                () -> core.execute(incoming, notAcknowledged.id(), command(notAcknowledged, "ACCEPT"))).code());
        state = clinical.acknowledge(incoming, state.id(), mutation(state));
        var accept = command(state, "ACCEPT");
        var completed = core.execute(incoming, state.id(), accept);
        assertEquals("COMPLETED", completed.status());
        assertEquals(completed, core.execute(incoming, completed.id(), accept));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "UPDATE handover_patient_snapshots SET content = '{}' WHERE id = ?", newCard.id()));
        assertEquals("1", clinical.cards(incoming, completed.id(), 1).getFirst().bed());
    }

    private HandoverClinicalService.Mutation mutation(HandoverService.Result value) {
        return new HandoverClinicalService.Mutation(UUID.randomUUID(), value.version(), value.revision());
    }

    private HandoverService.Command command(HandoverService.Result value, String action) {
        return new HandoverService.Command(UUID.randomUUID(), value.version(), value.revision(), action,
                "Синтетичний підсумок", false, true, false, "Синтетична причина");
    }
}
