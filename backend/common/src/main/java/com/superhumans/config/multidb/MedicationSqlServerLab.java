package com.superhumans.config.multidb;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.util.function.Function;

/** Local rehearsal only. Corporate destinations require a separately approved connection policy. */
public final class MedicationSqlServerLab {
    public static final String PROFILE = "llp-mssql-lab";
    static final int EXPECTED_SCHEMA_VERSION = 4;
    static final String URL = "jdbc:sqlserver://127.0.0.1:11433;databaseName=LLPLab;"
            + "encrypt=true;trustServerCertificate=true";

    private MedicationSqlServerLab() {
    }

    static HikariDataSource open(Function<String, String> environment) {
        String url = required(environment, "APP_MIS_DB_URL");
        String user = required(environment, "APP_MIS_DB_USERNAME");
        String password = required(environment, "APP_MIS_DB_PASSWORD");
        if (!URL.equals(url) || !"llp_test".equals(user)) {
            throw new IllegalStateException("Invalid APP_MIS_DB_URL or APP_MIS_DB_USERNAME for LLPLab");
        }
        var pool = new HikariDataSource();
        pool.setPoolName("llp-lab");
        pool.setJdbcUrl(url);
        pool.setUsername(user);
        pool.setPassword(password);
        pool.setMaximumPoolSize(4);
        pool.setMinimumIdle(0);
        pool.setConnectionTimeout(8000);
        pool.setConnectionInitSql("""
                SET QUOTED_IDENTIFIER ON;
                SET ANSI_NULLS ON;
                SET ANSI_PADDING ON;
                SET ANSI_WARNINGS ON;
                SET ARITHABORT ON;
                SET CONCAT_NULL_YIELDS_NULL ON;
                SET NUMERIC_ROUNDABORT OFF;
                """);
        pool.addDataSourceProperty("socketTimeout", "35000");
        pool.addDataSourceProperty("loginTimeout", "5");
        try (var connection = pool.getConnection();
                var statement = connection.createStatement();
                var rows = statement.executeQuery("""
                        SELECT MAX(schema_version) FROM llp.schema_history
                        WHERE DB_NAME() = 'LLPLab' AND USER_NAME() = 'llp_test'
                          AND HAS_PERMS_BY_NAME('llp','SCHEMA','ALTER') = 0
                          AND HAS_PERMS_BY_NAME('llp_transfer','SCHEMA','ALTER') = 0
                          AND HAS_PERMS_BY_NAME('llp.schema_history','OBJECT','INSERT') = 0
                          AND HAS_PERMS_BY_NAME('llp.schema_history','OBJECT','DELETE') = 0
                          AND HAS_PERMS_BY_NAME('llp.schema_history','OBJECT','UPDATE') = 0
                          AND EXISTS (SELECT 1 FROM sys.columns
                                      WHERE object_id=OBJECT_ID('llp.catalog_metadata')
                                        AND name='setting_key' AND collation_name='Latin1_General_100_BIN2')
                          AND EXISTS (SELECT 1 FROM sys.extended_properties
                                      WHERE class=0 AND name='LLPLab' AND value=N'synthetic-v1')
                        """)) {
            if (rows.next() && rows.getInt(1) == EXPECTED_SCHEMA_VERSION) {
                return pool;
            }
        } catch (SQLException | RuntimeException ignored) {
            // Driver exceptions may include credentials or endpoint details.
        }
        pool.close();
        throw new IllegalStateException("LLPLab unavailable or incompatible schema/permissions");
    }

    private static String required(Function<String, String> environment, String key) {
        String value = environment.apply(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing " + key);
        }
        return value;
    }
}
