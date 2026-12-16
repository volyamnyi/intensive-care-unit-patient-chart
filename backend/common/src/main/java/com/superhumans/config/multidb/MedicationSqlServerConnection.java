package com.superhumans.config.multidb;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Application connection to SQL Server for the medication sheet.
 *
 * <p>Reads only {@code APP_MIS_DB_URL}, {@code APP_MIS_DB_USERNAME} and
 * {@code APP_MIS_DB_PASSWORD}: locally they point at the Docker SQL Server,
 * production points them at the real MIS database. Kept separate from
 * {@link MedicationSqlServerLab} so the lab profile keeps its exact LLPLab,
 * marker and MIS-stub guarantees.
 */
public final class MedicationSqlServerConnection {
    static final int EXPECTED_SCHEMA_VERSION = 2;
    private static final String JDBC_PREFIX = "jdbc:sqlserver://";
    private static final Set<String> ALLOWED_PROPERTIES = Set.of(
            "databasename", "encrypt", "trustservercertificate",
            "applicationname", "logintimeout", "sockettimeout");
    private static final String CONNECTION_INIT_SQL = """
            SET QUOTED_IDENTIFIER ON;
            SET ANSI_NULLS ON;
            SET ANSI_PADDING ON;
            SET ANSI_WARNINGS ON;
            SET ARITHABORT ON;
            SET CONCAT_NULL_YIELDS_NULL ON;
            SET NUMERIC_ROUNDABORT OFF;
            """;

    private MedicationSqlServerConnection() {
    }

    static ConnectionSettings validate(Function<String, String> environment) {
        String url = required(environment, "APP_MIS_DB_URL");
        String user = required(environment, "APP_MIS_DB_USERNAME");
        String password = required(environment, "APP_MIS_DB_PASSWORD");
        validateUrl(url);
        return new ConnectionSettings(url, user, password);
    }

    static HikariDataSource open(Function<String, String> environment) {
        var settings = validate(environment);
        var pool = new HikariDataSource();
        pool.setPoolName("llp");
        pool.setJdbcUrl(settings.url());
        pool.setUsername(settings.user());
        pool.setPassword(settings.password());
        // The DBA contract caps the pool at 4; an explicit APP_DATASOURCE_POOL_MAX
        // (CI integration uses 2) may lower it but never raise it above 4.
        pool.setMaximumPoolSize(Math.min(4,
                Math.max(1, MultiDatabaseSupport.resolvePoolMax(System::getenv))));
        pool.setMinimumIdle(0);
        pool.setConnectionTimeout(8000);
        pool.setConnectionInitSql(CONNECTION_INIT_SQL);
        pool.addDataSourceProperty("socketTimeout", "35000");
        pool.addDataSourceProperty("loginTimeout", "5");
        try (var connection = pool.getConnection();
                var versionStatement = connection.createStatement();
                var versionRows = versionStatement.executeQuery(
                        "SELECT MAX(schema_version) FROM llp.schema_history");
                var sessionStatement = connection.createStatement();
                var sessionRows = sessionStatement.executeQuery("""
                        SELECT SESSIONPROPERTY('QUOTED_IDENTIFIER'), SESSIONPROPERTY('ANSI_NULLS'),
                               SESSIONPROPERTY('ANSI_PADDING'), SESSIONPROPERTY('ANSI_WARNINGS'),
                               SESSIONPROPERTY('ARITHABORT'), SESSIONPROPERTY('CONCAT_NULL_YIELDS_NULL'),
                               SESSIONPROPERTY('NUMERIC_ROUNDABORT')
                        """)) {
            if (versionRows.next() && versionRows.getInt(1) == EXPECTED_SCHEMA_VERSION
                    && sessionOptionsValid(sessionRows)) {
                return pool;
            }
        } catch (SQLException | RuntimeException ignored) {
            // Driver exceptions may include credentials or endpoint details.
        }
        pool.close();
        throw new IllegalStateException("LLP SQL Server unavailable or incompatible schema");
    }

    static void validateUrl(String url) {
        if (url == null || !url.startsWith(JDBC_PREFIX)) {
            throw invalidUrl();
        }
        String[] parts = url.substring(JDBC_PREFIX.length()).split(";", -1);
        validateAuthority(parts[0]);
        Map<String, String> properties = new HashMap<>();
        for (int index = 1; index < parts.length; index++) {
            String property = parts[index];
            int separator = property.indexOf('=');
            if (separator <= 0 || separator == property.length() - 1) {
                throw invalidUrl();
            }
            String key = property.substring(0, separator).trim().toLowerCase(Locale.ROOT);
            String value = property.substring(separator + 1).trim();
            if (!ALLOWED_PROPERTIES.contains(key) || value.isEmpty()
                    || properties.putIfAbsent(key, value) != null) {
                throw invalidUrl();
            }
        }
        if (properties.get("databasename") == null
                || !"true".equalsIgnoreCase(properties.get("encrypt"))) {
            throw invalidUrl();
        }
        String trust = properties.get("trustservercertificate");
        if (trust != null && !"true".equalsIgnoreCase(trust) && !"false".equalsIgnoreCase(trust)) {
            throw invalidUrl();
        }
    }

    private static void validateAuthority(String authority) {
        if (authority.isEmpty() || authority.contains("\\") || authority.contains("=")
                || authority.contains("@") || authority.chars().anyMatch(Character::isWhitespace)) {
            throw invalidUrl();
        }
        String host;
        String port;
        if (authority.startsWith("[")) {
            int close = authority.indexOf(']');
            if (close < 0) {
                throw invalidUrl();
            }
            host = authority.substring(1, close);
            if (!host.matches("[0-9A-Fa-f:.]+")) {
                throw invalidUrl();
            }
            String rest = authority.substring(close + 1);
            if (rest.isEmpty()) {
                port = null;
            } else if (rest.startsWith(":") && rest.length() > 1) {
                port = rest.substring(1);
            } else {
                throw invalidUrl();
            }
        } else {
            int colon = authority.indexOf(':');
            if (colon >= 0 && authority.indexOf(':', colon + 1) >= 0) {
                throw invalidUrl();
            }
            host = colon < 0 ? authority : authority.substring(0, colon);
            port = colon < 0 ? null : authority.substring(colon + 1);
            if (!host.matches("[A-Za-z0-9._-]+")) {
                throw invalidUrl();
            }
        }
        if (host.isEmpty()) {
            throw invalidUrl();
        }
        if (port != null) {
            if (!port.matches("\\d{1,5}")) {
                throw invalidUrl();
            }
            int value = Integer.parseInt(port);
            if (value < 1 || value > 65535) {
                throw invalidUrl();
            }
        }
    }

    private static boolean sessionOptionsValid(ResultSet rows) throws SQLException {
        if (!rows.next()) {
            return false;
        }
        for (int column = 1; column <= 7; column++) {
            Object value = rows.getObject(column);
            int expected = column == 7 ? 0 : 1;
            if (!(value instanceof Number number) || number.intValue() != expected) {
                return false;
            }
        }
        return true;
    }

    private static String required(Function<String, String> environment, String key) {
        String value = environment.apply(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing " + key);
        }
        return value;
    }

    private static IllegalStateException invalidUrl() {
        return new IllegalStateException("Invalid APP_MIS_DB_URL");
    }

    record ConnectionSettings(String url, String user, String password) {
    }
}
