package com.superhumans.integration;

import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Issue #514: the canonical store accepts {@code handover} as a fifth module and
 * still rejects any unknown module. The migration is a new changeset because
 * {@code core/009} is already applied; this test is the enforcement proof.
 */
class AuditHandoverModuleConstraintIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    @Qualifier("coreLazyDataSource")
    DataSource coreLazyDataSource;

    @Autowired
    @Qualifier("coreTransactionManager")
    PlatformTransactionManager coreTransactionManager;

    @Test
    void handoverModuleIsAcceptedAndUnknownModulesAreStillRejected() {
        JdbcTemplate jdbc = new JdbcTemplate(coreLazyDataSource);
        TransactionTemplate transaction = new TransactionTemplate(coreTransactionManager);

        assertThat(jdbc.queryForObject("SELECT pg_get_constraintdef(oid) FROM pg_constraint "
                + "WHERE conname = 'ck_audit_events_module'", String.class))
                .contains("handover");

        // One transaction, rolled back at the end: the accepted insert proves the new
        // module reaches the CHECK, the rejected one proves unknown values still fail.
        // The canonical append-only store is not polluted by a green run.
        transaction.executeWithoutResult(status -> {
            insert(jdbc, "handover");
            assertThatThrownBy(() -> insert(jdbc, "handover_unknown"))
                    .isInstanceOf(DataAccessException.class);
            status.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE module IN "
                + "('handover', 'handover_unknown')", Integer.class)).isZero();
    }

    private static void insert(JdbcTemplate jdbc, String module) {
        jdbc.update("INSERT INTO audit_events (audit_id, schema_version, occurred_at, event_class, module, "
                        + "functional_area, action, action_type, criticality, actor_type, outcome, retention_class, "
                        + "retention_until, event_payload) VALUES (?, 1, CURRENT_TIMESTAMP, 'BUSINESS', ?, 'duty', "
                        + "'handover.duty.confirm', 'SIGN', 'MEDIUM', 'USER', 'SUCCESS', 'STANDARD', "
                        + "CURRENT_TIMESTAMP + INTERVAL '2 years', CAST('{}' AS jsonb))",
                UUID.randomUUID(), module);
    }
}