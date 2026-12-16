package com.superhumans.llp.transfer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * One read-only REPEATABLE READ snapshot for a whole transfer generation.
 *
 * <p>The stable fingerprint covers the database identity and the cluster
 * start, not the transaction snapshot id. A restart of the source cluster
 * therefore refuses to continue an existing run. The per-row cursor digest is
 * the second guard against mixing a resumed run with changed data.
 */
final class SourceSnapshot implements AutoCloseable {
    static {
        try {
            Class.forName("org.postgresql.Driver");
        } catch (ClassNotFoundException missing) {
            throw new ExceptionInInitializerError(missing);
        }
    }

    private final Connection connection;
    private final String fingerprint;
    private final String snapshotId;

    private SourceSnapshot(Connection connection, String fingerprint, String snapshotId) {
        this.connection = connection;
        this.fingerprint = fingerprint;
        this.snapshotId = snapshotId;
    }

    static SourceSnapshot open(String role, String url, String user, String password,
            String expectedDatabase) {
        Safety.validateSource(role, url, user, password);
        if (!expectedDatabase.equals(Safety.database(url))) {
            throw new TransferException("UNEXPECTED_LAB_SOURCE_DATABASE_" + role);
        }
        try {
            Connection connection = DriverManager.getConnection(url, user, password);
            connection.setAutoCommit(false);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setReadOnly(true);
            try (Statement statement = connection.createStatement();
                    ResultSet rows = statement.executeQuery("""
                            SELECT current_setting('transaction_read_only'),
                                   current_setting('transaction_isolation')
                            """)) {
                if (!rows.next() || !"on".equals(rows.getString(1))
                        || !"repeatable read".equals(rows.getString(2))) {
                    closeQuietly(connection);
                    throw new TransferException("SOURCE_NOT_READ_ONLY");
                }
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET LOCAL statement_timeout = '300s'");
            }
            String fingerprint = fingerprint(connection);
            String snapshotId = snapshot(connection);
            return new SourceSnapshot(connection, fingerprint, snapshotId);
        } catch (SQLException failure) {
            throw new TransferException("SOURCE_UNAVAILABLE_" + role, failure);
        }
    }

    private static String fingerprint(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("""
                        SELECT current_database(),
                               (SELECT oid FROM pg_database WHERE datname=current_database()),
                               to_char(pg_postmaster_start_time() AT TIME ZONE 'UTC',
                                       'YYYY-MM-DD"T"HH24:MI:SS.US'),
                               (SELECT system_identifier FROM pg_control_system())
                        """)) {
            if (!rows.next()) {
                throw new SQLException("Source identity is unavailable");
            }
            String identity = rows.getString(1) + "|" + rows.getString(2) + "|"
                    + rows.getString(3) + "|" + rows.getString(4);
            try {
                return Manifest.hex(MessageDigest.getInstance("SHA-256")
                        .digest(identity.getBytes(StandardCharsets.UTF_8)));
            } catch (NoSuchAlgorithmException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
    }

    private static String snapshot(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT txid_current_snapshot()")) {
            return rows.next() ? rows.getString(1) : "unknown";
        }
    }

    Connection connection() {
        return connection;
    }

    String fingerprint() {
        return fingerprint;
    }

    String snapshotId() {
        return snapshotId;
    }

    @Override
    public void close() {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            // Closing is best-effort after a failed read-only transaction.
        }
        closeQuietly(connection);
    }

    private static void closeQuietly(Connection connection) {
        try {
            connection.close();
        } catch (SQLException ignored) {
            // Nothing useful can be done here.
        }
    }
}
