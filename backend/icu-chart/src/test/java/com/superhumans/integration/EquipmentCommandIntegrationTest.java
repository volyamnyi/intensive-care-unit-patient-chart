package com.superhumans.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.superhumans.equipment.EquipmentCommandExecutor;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * #524: the equipment command boundary uses the core JPA transaction for
 * transaction-aware JDBC. A failed command or a failed audit append must leave
 * neither the business row nor the audit fact.
 */
class EquipmentCommandIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    @Qualifier("coreJdbcTemplate")
    private JdbcTemplate coreJdbc;

    @Autowired
    @Qualifier("coreTransactionManager")
    private PlatformTransactionManager coreTransactionManager;

    @Autowired
    private EquipmentCommandExecutor executor;

    @Test
    void coreJdbcSeesTheSameTransactionAndRollsBack() {
        String key = "eq-tx-" + UUID.randomUUID();
        TransactionTemplate transaction = new TransactionTemplate(coreTransactionManager);
        try {
            transaction.executeWithoutResult(status -> {
                insert(key);
                assertThat(count(key)).isEqualTo(1);
                status.setRollbackOnly();
            });
            assertThat(count(key)).isZero();
        } finally {
            coreJdbc.update("DELETE FROM system_settings WHERE key=?", key);
        }
    }

    @Test
    void executorCommitsACommandAndRollsBackAFailedOne() {
        String committed = "eq-tx-ok-" + UUID.randomUUID();
        String rolledBack = "eq-tx-fail-" + UUID.randomUUID();
        try {
            executor.execute(() -> {
                insert(committed);
                return committed;
            });
            assertThat(count(committed)).isEqualTo(1);

            assertThatThrownBy(() -> executor.execute(() -> {
                insert(rolledBack);
                throw new IllegalStateException("command failed");
            })).isInstanceOf(IllegalStateException.class);
            assertThat(count(rolledBack)).isZero();
        } finally {
            coreJdbc.update("DELETE FROM system_settings WHERE key IN (?, ?)", committed, rolledBack);
        }
    }

    private void insert(String key) {
        coreJdbc.update("""
                INSERT INTO system_settings
                    (id, created_at, created_by, updated_at, updated_by, version, is_deleted, key, value, description)
                VALUES (?, NOW(), 0, NOW(), 0, 0, FALSE, ?, 'test', 'equipment command transaction test')
                """, UUID.randomUUID(), key);
    }

    private int count(String key) {
        Integer value = coreJdbc.queryForObject(
                "SELECT COUNT(*) FROM system_settings WHERE key=?", Integer.class, key);
        return value == null ? 0 : value;
    }
}