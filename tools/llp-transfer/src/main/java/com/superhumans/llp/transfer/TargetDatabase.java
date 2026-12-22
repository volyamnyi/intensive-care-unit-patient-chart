package com.superhumans.llp.transfer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** SQL Server target: one loader session, one transaction per batch. */
final class TargetDatabase implements AutoCloseable {
    static {
        try {
            Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
        } catch (ClassNotFoundException missing) {
            throw new ExceptionInInitializerError(missing);
        }
    }

    record Run(UUID runId, String sourceFingerprint, String manifestHash, String status) {
    }

    record Checkpoint(int ordinal, String tableName, String lastKey, String lastDigest,
                       long rowsSeen, long rowsInserted, boolean complete) {
    }

    record Written(int inserted, String lastKey, String lastDigest) {
    }

    private final Connection connection;

    private TargetDatabase(Connection connection) {
        this.connection = connection;
    }

    static TargetDatabase open() {
        String url = Safety.required("APP_MIS_DB_URL");
        String user = Safety.required("APP_MIS_DB_USERNAME");
        String password = Safety.required("APP_MIS_DB_PASSWORD");
        Safety.validateTarget(url, user, password);
        Connection connection = null;
        try {
            connection = DriverManager.getConnection(url, user, password);
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.execute("""
                        SET QUOTED_IDENTIFIER ON;
                        SET ANSI_NULLS ON;
                        SET ANSI_PADDING ON;
                        SET ANSI_WARNINGS ON;
                        SET ARITHABORT ON;
                        SET CONCAT_NULL_YIELDS_NULL ON;
                        SET NUMERIC_ROUNDABORT OFF;
                        SET XACT_ABORT ON;
                        """);
            }
            TargetDatabase target = new TargetDatabase(connection);
            target.assertReady();
            target.acquireLoaderLock();
            return target;
        } catch (SQLException failure) {
            closeQuietly(connection);
            throw new TransferException("TARGET_UNAVAILABLE", failure);
        } catch (RuntimeException failure) {
            closeQuietly(connection);
            throw failure;
        }
    }

    private static void closeQuietly(Connection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException ignored) {
            // Best effort.
        }
    }

    private void assertReady() throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("""
                        SELECT DB_NAME(), USER_NAME(),
                               (SELECT COUNT(*) FROM sys.extended_properties
                                WHERE class=0 AND name='LLPLab' AND value=N'synthetic-v1'),
                               (SELECT MAX(schema_version) FROM llp.schema_history),
                               HAS_PERMS_BY_NAME('llp','SCHEMA','ALTER'),
                               HAS_PERMS_BY_NAME('llp_transfer','SCHEMA','INSERT'),
                               HAS_PERMS_BY_NAME('llp_transfer','SCHEMA','UPDATE'),
                               HAS_PERMS_BY_NAME('llp_transfer','SCHEMA','DELETE')
                        WHERE HAS_PERMS_BY_NAME('llp_transfer','SCHEMA','ALTER')=0
                          AND HAS_PERMS_BY_NAME('llp.schema_history','OBJECT','INSERT')=0
                          AND HAS_PERMS_BY_NAME('llp.schema_history','OBJECT','UPDATE')=0
                          AND HAS_PERMS_BY_NAME('llp.schema_history','OBJECT','DELETE')=0
                          AND EXISTS (SELECT 1 FROM sys.columns
                                      WHERE object_id=OBJECT_ID('llp.catalog_metadata')
                                        AND name='setting_key' AND collation_name='Latin1_General_100_BIN2')
                        """)) {
            if (!rows.next() || !"LLPLab".equals(rows.getString(1))
                    || !"llp_test".equals(rows.getString(2)) || rows.getInt(3) != 1
                    || rows.getInt(4) != 4 || rows.getInt(5) != 0
                    || rows.getInt(6) != 1 || rows.getInt(7) != 1 || rows.getInt(8) != 1) {
                throw new TransferException("TARGET_NOT_READY");
            }
        }
        connection.commit();
    }

    private void acquireLoaderLock() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    DECLARE @result int;
                    EXEC @result = sp_getapplock @Resource=N'llp.transfer', @LockMode=N'Exclusive',
                        @LockOwner=N'Session', @LockTimeout=0;
                    IF @result < 0 THROW 52100, 'Transfer loader lock is held', 1;
                    """);
        }
        connection.commit();
    }

    Connection connection() {
        return connection;
    }

    long businessRows() throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT SUM(rows) FROM (");
        for (int i = 0; i < Manifest.tables().size(); i++) {
            if (i > 0) {
                sql.append(" UNION ALL ");
            }
            sql.append("SELECT COUNT_BIG(*) AS rows FROM ")
                    .append(Manifest.tables().get(i).targetTable());
        }
        sql.append(") x");
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(sql.toString())) {
            if (!rows.next()) {
                throw new SQLException("Target row count is unavailable");
            }
            long value = rows.getLong(1);
            return rows.wasNull() ? 0 : value;
        }
    }

    Run findRun() throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet count = statement.executeQuery("SELECT COUNT_BIG(*) FROM llp_transfer.transfer_run")) {
            if (count.next() && count.getLong(1) > 1) {
                throw new TransferException("MULTIPLE_TRANSFER_RUNS");
            }
        }
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("""
                        SELECT TOP (1) run_id, source_fingerprint, manifest_hash, status
                        FROM llp_transfer.transfer_run ORDER BY started_at DESC
                        """)) {
            if (!rows.next()) {
                return null;
            }
            return new Run(UUID.fromString(rows.getString(1)), rows.getString(2),
                    rows.getString(3), rows.getString(4));
        }
    }

    UUID createRun(String sourceFingerprint, String manifestHash) throws SQLException {
        UUID runId = UUID.randomUUID();
        try (PreparedStatement insert = connection.prepareStatement("""
                INSERT INTO llp_transfer.transfer_run
                    (run_id, source_fingerprint, manifest_hash, status, started_at, updated_at)
                VALUES (CONVERT(uniqueidentifier, ?), ?, ?, 'RUNNING', SYSDATETIMEOFFSET(), SYSDATETIMEOFFSET())
                """)) {
            insert.setString(1, runId.toString());
            insert.setString(2, sourceFingerprint);
            insert.setString(3, manifestHash);
            insert.executeUpdate();
        }
        connection.commit();
        return runId;
    }

    void updateRun(UUID runId, String status, String reason) throws SQLException {
        try (PreparedStatement update = connection.prepareStatement("""
                UPDATE llp_transfer.transfer_run SET status=?, updated_at=SYSDATETIMEOFFSET(),
                    finished_at=CASE WHEN ?='RUNNING' THEN NULL ELSE SYSDATETIMEOFFSET() END,
                    reason_code=?
                WHERE run_id=CONVERT(uniqueidentifier, ?)
                """)) {
            update.setString(1, status);
            update.setString(2, status);
            if (reason == null) {
                update.setNull(3, Types.NVARCHAR);
            } else {
                update.setString(3, reason);
            }
            update.setString(4, runId.toString());
            if (update.executeUpdate() != 1) {
                throw new TransferException("TRANSFER_RUN_MISSING");
            }
        }
        connection.commit();
    }

    Map<Integer, Checkpoint> loadCheckpoints(UUID runId) throws SQLException {
        Map<Integer, Checkpoint> checkpoints = new LinkedHashMap<>();
        try (PreparedStatement query = connection.prepareStatement("""
                SELECT ordinal, table_name, last_key, last_row_digest, rows_seen, rows_inserted, is_complete
                FROM llp_transfer.transfer_checkpoint WHERE run_id=CONVERT(uniqueidentifier, ?) ORDER BY ordinal
                """)) {
            query.setString(1, runId.toString());
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    checkpoints.put(rows.getInt(1), new Checkpoint(rows.getInt(1), rows.getString(2),
                            rows.getString(3), rows.getString(4), rows.getLong(5), rows.getLong(6),
                            rows.getBoolean(7)));
                }
            }
        }
        connection.commit();
        return checkpoints;
    }

    List<Checkpoint> checkpoints(UUID runId) throws SQLException {
        return new ArrayList<>(loadCheckpoints(runId).values());
    }

    Written writeBatch(UUID runId, Manifest.Table table, List<TransferValues.Row> rows,
            String lastKey, String lastDigest, boolean complete, TestHook hook) {
        try {
            int inserted = 0;
            if (!rows.isEmpty()) {
                inserted = insertMissing(runId, table, rows);
            }
            mergeCheckpoint(runId, table, lastKey, lastDigest, rows.size(), inserted, complete);
            try (PreparedStatement touch = connection.prepareStatement("""
                    UPDATE llp_transfer.transfer_run SET updated_at=SYSDATETIMEOFFSET() WHERE run_id=CONVERT(uniqueidentifier, ?)
                    """)) {
                touch.setString(1, runId.toString());
                touch.executeUpdate();
            }
            hook.beforeCommit();
            connection.commit();
            hook.afterCommit();
            return new Written(inserted, lastKey, lastDigest);
        } catch (SQLException failure) {
            rollbackQuietly();
            throw new TransferException("TARGET_WRITE_FAILED", failure);
        } catch (RuntimeException failure) {
            rollbackQuietly();
            throw failure;
        }
    }

    private void rollbackQuietly() {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            // The original failure is more useful.
        }
    }

    private int insertMissing(UUID runId, Manifest.Table table, List<TransferValues.Row> rows)
            throws SQLException {
        Map<String, TransferValues.Row> existing = new HashMap<>();
        String columns = columns(table);
        String placeholders = String.join(",", java.util.Collections.nCopies(rows.size(), "?"));
        String lookup = "SELECT " + columns + " FROM " + table.targetTable()
                + " WITH (UPDLOCK, HOLDLOCK) WHERE [" + table.targetKey() + "] IN (" + placeholders + ")";
        try (PreparedStatement query = connection.prepareStatement(lookup)) {
            for (int i = 0; i < rows.size(); i++) {
                query.setString(i + 1, TransferValues.key(table, rows.get(i)));
            }
            try (ResultSet found = query.executeQuery()) {
                while (found.next()) {
                    TransferValues.Row row = TransferValues.readTarget(found, table);
                    existing.put(TransferValues.key(table, row), row);
                }
            }
        }
        List<TransferValues.Row> missing = new ArrayList<>();
        for (TransferValues.Row row : rows) {
            TransferValues.Row current = existing.get(TransferValues.key(table, row));
            if (current != null) {
                if (!TransferValues.digest(table, current).equals(TransferValues.digest(table, row))) {
                    throw new TransferException("TRANSFER_CONFLICT: " + table.name());
                }
            } else {
                missing.add(row);
            }
        }
        if (missing.isEmpty()) {
            return 0;
        }
        String insertSql = "INSERT INTO " + table.targetTable() + " (" + columns + ") VALUES ("
                + String.join(",", java.util.Collections.nCopies(table.columns().size(), "?")) + ")";
        int inserted = 0;
        try (PreparedStatement insert = connection.prepareStatement(insertSql)) {
            for (TransferValues.Row row : missing) {
                TransferValues.bind(insert, table, row, 1);
                insert.addBatch();
                inserted++;
            }
            int[] counts = insert.executeBatch();
            for (int count : counts) {
                if (count == 0) {
                    throw new TransferException("TARGET_INSERT_NOT_APPLIED: " + table.name());
                }
            }
        }
        return inserted;
    }

    private void mergeCheckpoint(UUID runId, Manifest.Table table, String lastKey, String lastDigest,
            long seenDelta, long insertedDelta, boolean complete) throws SQLException {
        try (PreparedStatement merge = connection.prepareStatement("""
                MERGE llp_transfer.transfer_checkpoint WITH (UPDLOCK, HOLDLOCK) AS t
                USING (SELECT CONVERT(uniqueidentifier, ?) AS run_id, ? AS ordinal, ? AS table_name) AS s
                    ON t.run_id=s.run_id AND t.ordinal=s.ordinal
                WHEN MATCHED THEN UPDATE SET last_key=?, last_row_digest=?,
                    rows_seen=t.rows_seen+?, rows_inserted=t.rows_inserted+?, is_complete=?,
                    updated_at=SYSDATETIMEOFFSET()
                WHEN NOT MATCHED THEN INSERT
                    (run_id, ordinal, table_name, last_key, last_row_digest,
                     rows_seen, rows_inserted, is_complete, updated_at)
                    VALUES (CONVERT(uniqueidentifier, ?), ?, ?, ?, ?, ?, ?, ?, SYSDATETIMEOFFSET());
                """)) {
            int ordinal = Manifest.tables().indexOf(table);
            merge.setString(1, runId.toString());
            merge.setInt(2, ordinal);
            merge.setString(3, table.name());
            setNullable(merge, 4, lastKey);
            setNullable(merge, 5, lastDigest);
            merge.setLong(6, seenDelta);
            merge.setLong(7, insertedDelta);
            merge.setBoolean(8, complete);
            merge.setString(9, runId.toString());
            merge.setInt(10, ordinal);
            merge.setString(11, table.name());
            setNullable(merge, 12, lastKey);
            setNullable(merge, 13, lastDigest);
            merge.setLong(14, seenDelta);
            merge.setLong(15, insertedDelta);
            merge.setBoolean(16, complete);
            merge.executeUpdate();
        }
    }

    void recordVerification(UUID runId, long sourceRows, long targetRows, long discrepancies)
            throws SQLException {
        try (PreparedStatement merge = connection.prepareStatement("""
                MERGE llp_transfer.transfer_verification WITH (UPDLOCK, HOLDLOCK) AS t
                USING (SELECT CONVERT(uniqueidentifier, ?) AS run_id) AS s ON t.run_id=s.run_id
                WHEN MATCHED THEN UPDATE SET verified_at=SYSDATETIMEOFFSET(), manifest_hash=?,
                    source_rows=?, target_rows=?, discrepancies=?
                WHEN NOT MATCHED THEN INSERT
                    (run_id, verified_at, manifest_hash, source_rows, target_rows, discrepancies)
                    VALUES (CONVERT(uniqueidentifier, ?), SYSDATETIMEOFFSET(), ?, ?, ?, ?);
                """)) {
            merge.setString(1, runId.toString());
            merge.setString(2, Manifest.sha256());
            merge.setLong(3, sourceRows);
            merge.setLong(4, targetRows);
            merge.setLong(5, discrepancies);
            merge.setString(6, runId.toString());
            merge.setString(7, Manifest.sha256());
            merge.setLong(8, sourceRows);
            merge.setLong(9, targetRows);
            merge.setLong(10, discrepancies);
            merge.executeUpdate();
        }
        // Commit the report and its status together, including on repeat verification.
        updateRun(runId, discrepancies == 0 ? "VERIFIED" : "FAILED",
                discrepancies == 0 ? null : "VERIFY_MISMATCH");
    }

    @Override
    public void close() {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    EXEC sp_releaseapplock @Resource=N'llp.transfer', @LockOwner=N'Session';
                    """);
        } catch (SQLException ignored) {
            // The session lock is released when the connection closes.
        }
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            // Best effort.
        }
        try {
            connection.close();
        } catch (SQLException ignored) {
            // Best effort.
        }
    }

    private static String columns(Manifest.Table table) {
        return String.join(",", table.columns().stream().map(column -> "[" + column.name() + "]").toList());
    }

    private static void setNullable(PreparedStatement statement, int index, String value)
            throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.NVARCHAR);
        } else {
            statement.setString(index, value);
        }
    }
}
