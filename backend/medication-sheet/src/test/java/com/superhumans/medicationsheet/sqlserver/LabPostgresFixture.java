package com.superhumans.medicationsheet.sqlserver;

import java.sql.Connection;
import java.sql.SQLException;
import liquibase.exception.LiquibaseException;
import liquibase.integration.spring.SpringLiquibase;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Prepare the ephemeral source independently of test execution order. */
final class LabPostgresFixture {
    private LabPostgresFixture() {
    }

    static Connection open(String password) throws LiquibaseException, SQLException {
        var fixture = new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:15433/llp_fixture",
                "llp_fixture", password);
        var sourceSchema = new SpringLiquibase();
        sourceSchema.setDataSource(fixture);
        sourceSchema.setChangeLog("classpath:/db/changelog/db.changelog-master-med.yaml");
        sourceSchema.afterPropertiesSet();
        return fixture.getConnection();
    }
}
