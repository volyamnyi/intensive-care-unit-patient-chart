package com.superhumans.llp.transfer;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Keyset-ordered copy. A batch and its cursor commit in one target transaction. */
final class TransferEngine {
    private static final int BATCH = 500;

    record TableSummary(String table, long rowsSeen, long rowsInserted, boolean complete) {
    }

    record Summary(UUID runId, String status, List<TableSummary> tables) {
    }

    private final SourceSnapshot source;
    private final SourceSnapshot core;
    private final TargetDatabase target;
    private final TestHook hook;

    TransferEngine(SourceSnapshot source, SourceSnapshot core, TargetDatabase target, TestHook hook) {
        this.source = source;
        this.core = core;
        this.target = target;
        this.hook = hook;
    }

    Summary run() {
        try {
            return runInternal();
        } catch (SQLException failure) {
            throw new TransferException("TRANSFER_FAILED", failure);
        }
    }

    private Summary runInternal() throws SQLException {
        Manifest.validateSource(source.connection(), false);
        Manifest.validateSource(core.connection(), true);
        Manifest.validateTarget(target.connection());
        String manifestHash = Manifest.sha256();
        String fingerprint = Manifest.combineFingerprints(source.fingerprint(), core.fingerprint());
        TargetDatabase.Run run = target.findRun();
        if (run == null) {
            if (target.businessRows() > 0) {
                throw new TransferException("TARGET_NOT_EMPTY");
            }
            UUID created = target.createRun(fingerprint, manifestHash);
            run = new TargetDatabase.Run(created, fingerprint, manifestHash, "RUNNING");
        } else {
            if (!manifestHash.equals(run.manifestHash())) {
                throw new TransferException("MANIFEST_MISMATCH");
            }
            if (!fingerprint.equals(run.sourceFingerprint())) {
                throw new TransferException("SOURCE_FINGERPRINT_MISMATCH");
            }
            if ("VERIFIED".equals(run.status())) {
                return new Summary(run.runId(), "VERIFIED", target.checkpoints(run.runId()).stream()
                        .map(checkpoint -> new TableSummary(checkpoint.tableName(),
                                checkpoint.rowsSeen(), checkpoint.rowsInserted(), checkpoint.complete()))
                        .toList());
            }
            if (!"RUNNING".equals(run.status()) && !"TRANSFERRED".equals(run.status())) {
                throw new TransferException("RUN_NOT_RESUMABLE");
            }
        }
        Map<Integer, TargetDatabase.Checkpoint> checkpoints = target.loadCheckpoints(run.runId());
        List<TableSummary> summary = new ArrayList<>();
        for (Manifest.Table table : Manifest.tables()) {
            int ordinal = Manifest.tables().indexOf(table);
            TargetDatabase.Checkpoint checkpoint = checkpoints.get(ordinal);
            if (checkpoint != null && checkpoint.complete()) {
                summary.add(new TableSummary(table.name(), checkpoint.rowsSeen(),
                        checkpoint.rowsInserted(), true));
                continue;
            }
            summary.add(copyTable(run.runId(), table, checkpoint));
        }
        target.updateRun(run.runId(), "TRANSFERRED", null);
        return new Summary(run.runId(), "TRANSFERRED", summary);
    }

    private TableSummary copyTable(UUID runId, Manifest.Table table,
            TargetDatabase.Checkpoint checkpoint) {
        String lastKey = checkpoint == null ? null : checkpoint.lastKey();
        String lastDigest = checkpoint == null ? null : checkpoint.lastDigest();
        long seen = checkpoint == null ? 0 : checkpoint.rowsSeen();
        long inserted = checkpoint == null ? 0 : checkpoint.rowsInserted();
        if (lastKey != null && !cursorStillMatches(table, lastKey, lastDigest)) {
            throw new TransferException("SOURCE_CURSOR_CHANGED: " + table.name());
        }
        while (true) {
            List<TransferValues.Row> batch = readBatch(table, lastKey);
            if (batch.isEmpty()) {
                target.writeBatch(runId, table, List.of(), lastKey, lastDigest, true, hook);
                return new TableSummary(table.name(), seen, inserted, true);
            }
            for (TransferValues.Row row : batch) {
                TransferValues.checkTargetLength(table, row);
            }
            String batchKey = TransferValues.key(table, batch.getLast());
            String batchDigest = TransferValues.digest(table, batch.getLast());
            TargetDatabase.Written written = target.writeBatch(runId, table, batch,
                    batchKey, batchDigest, false, hook);
            seen += batch.size();
            inserted += written.inserted();
            lastKey = batchKey;
            lastDigest = batchDigest;
            if (batch.size() < BATCH) {
                target.writeBatch(runId, table, List.of(), lastKey, lastDigest, true, hook);
                return new TableSummary(table.name(), seen, inserted, true);
            }
        }
    }

    private boolean cursorStillMatches(Manifest.Table table, String lastKey, String expectedDigest) {
        TransferValues.Row row = readCursorRow(table, lastKey);
        return row != null && expectedDigest != null
                && expectedDigest.equals(TransferValues.digest(table, row));
    }

    private List<TransferValues.Row> readBatch(Manifest.Table table, String lastKey) {
        Connection connection = table.catalogMetadata() ? core.connection() : source.connection();
        try {
            if (table.catalogMetadata()) {
                return readCatalogBatch(connection, lastKey != null);
            }
            StringBuilder sql = new StringBuilder("SELECT ")
                    .append(columns(table)).append(" FROM ").append(table.sourceTable());
            if (lastKey != null) {
                sql.append(" WHERE ").append(table.sourceKey()).append(" > ?::uuid");
            }
            sql.append(" ORDER BY ").append(table.sourceKey()).append(" LIMIT ?");
            try (PreparedStatement query = connection.prepareStatement(sql.toString())) {
                int parameter = 1;
                if (lastKey != null) {
                    query.setString(parameter++, UUID.fromString(lastKey).toString());
                }
                query.setInt(parameter, BATCH);
                query.setFetchSize(BATCH);
                return readRows(query, table);
            }
        } catch (SQLException failure) {
            throw new TransferException("SOURCE_READ_FAILED: " + table.name(), failure);
        }
    }

    private List<TransferValues.Row> readCatalogBatch(Connection connection, boolean alreadyCopied) {
        if (alreadyCopied) {
            return List.of();
        }
        try (PreparedStatement query = connection.prepareStatement("""
                SELECT key AS setting_key, value AS setting_value
                FROM public.system_settings WHERE key=?
                """)) {
            query.setString(1, Manifest.CATALOG_KEY);
            query.setFetchSize(1);
            return readRows(query, table("catalog_metadata"));
        } catch (SQLException failure) {
            throw new TransferException("SOURCE_READ_FAILED: catalog_metadata", failure);
        }
    }

    private TransferValues.Row readCursorRow(Manifest.Table table, String lastKey) {
        Connection connection = table.catalogMetadata() ? core.connection() : source.connection();
        try {
            String sql = table.catalogMetadata()
                    ? "SELECT key AS setting_key, value AS setting_value FROM public.system_settings"
                            + " WHERE key=?"
                    : "SELECT " + columns(table) + " FROM " + table.sourceTable()
                            + " WHERE " + table.sourceKey() + "="
                            + (table.keyKind() == Manifest.Kind.UUID ? "?::uuid" : "?");
            try (PreparedStatement query = connection.prepareStatement(sql)) {
                query.setString(1, lastKey);
                try (ResultSet rows = query.executeQuery()) {
                    return rows.next() ? TransferValues.readSource(rows, table) : null;
                }
            }
        } catch (SQLException failure) {
            throw new TransferException("SOURCE_CURSOR_READ_FAILED: " + table.name(), failure);
        }
    }

    private static List<TransferValues.Row> readRows(PreparedStatement query, Manifest.Table table)
            throws SQLException {
        List<TransferValues.Row> rows = new ArrayList<>();
        try (ResultSet result = query.executeQuery()) {
            while (result.next()) {
                rows.add(TransferValues.readSource(result, table));
            }
        }
        return rows;
    }

    private static Manifest.Table table(String name) {
        return Manifest.tables().stream().filter(table -> table.name().equals(name)).findFirst()
                .orElseThrow(() -> new TransferException("MANIFEST_TABLE_MISSING"));
    }

    private static String columns(Manifest.Table table) {
        return String.join(",", table.columns().stream().map(Manifest.Column::name).toList());
    }
}
