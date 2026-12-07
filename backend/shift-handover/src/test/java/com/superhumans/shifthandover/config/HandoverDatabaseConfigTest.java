package com.superhumans.shifthandover.config;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class HandoverDatabaseConfigTest {
    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(HandoverDatabaseConfig.class);

    @Test
    void disabledByDefaultWithoutAnyDatabaseSettings() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean("handoverDataSource");
            assertThat(context).doesNotHaveBean("handoverTransactionManager");
            assertThat(context).doesNotHaveBean("handoverLiquibase");
            assertThat(context).doesNotHaveBean("handoverAuditOutboxStore");
            assertThat(context).doesNotHaveBean("handoverAudit");
        });
    }

    @Test
    void enabledWithoutExplicitSettingsFailsClosed() {
        runner.withPropertyValues("app.handover.enabled=true").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseMessage(
                    "Explicit handover PostgreSQL settings required: "
                            + "app.handover.datasource.jdbc-url, username and a non-blank password");
        });
    }
}
