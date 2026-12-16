package com.superhumans.medicationsheet.sqlserver;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Synthetic rehearsal only. Both connections belong to the test and are rolled back by it. */
final class LabSnapshotCopy {
    static final List<String> TABLES = List.of(
            "prescription_lists", "prescription_items", "prescription_item_days",
            "prescription_day_parts", "prescription_executions", "prescription_signatures",
            "vital_sign_lists", "vital_sign_days", "vital_sign_entries",
            "drug_interaction_drugs", "drug_interaction_pairs", "audit_outbox");

    private record Column(String name, String type) {
        Object value(ResultSet row, int index) throws SQLException {
            return switch (type) {
                case "uuid" -> row.getString(index) == null ? null : row.getString(index).toLowerCase(Locale.ROOT);
                case "timestamp" -> row.getObject(index, LocalDateTime.class);
                case "timestamptz" -> {
                    OffsetDateTime value = row.getObject(index, OffsetDateTime.class);
                    yield value == null ? null : value.withOffsetSameInstant(ZoneOffset.UTC);
                }
                case "date" -> row.getObject(index, LocalDate.class);
                case "bool" -> row.getObject(index, Boolean.class);
                case "int4" -> row.getObject(index, Integer.class);
                case "int8" -> row.getObject(index, Long.class);
                case "numeric" -> row.getBigDecimal(index);
                case "varchar", "bpchar", "text", "jsonb" -> row.getString(index);
                default -> throw new SQLException("Unmapped type in laboratory snapshot");
            };
        }
    }

    private LabSnapshotCopy() {
    }

    static int copy(Connection source, Connection target, int tableLimit, boolean verifyOnly) throws SQLException {
        if (!"llp_fixture".equals(source.getCatalog()) || !"LLPLab".equals(target.getCatalog())
                || source.getAutoCommit() || target.getAutoCommit()) {
            throw new SQLException("Expected isolated laboratory transactions");
        }
        int inserted = 0;
        for (String table : TABLES.subList(0, tableLimit)) {
            String key = table.equals("audit_outbox") ? "audit_id" : "id";
            try (var select = source.createStatement()) {
                select.setFetchSize(256);
                try (var rows = select.executeQuery("SELECT * FROM public." + table + " ORDER BY " + key)) {
                    var meta = rows.getMetaData();
                    List<Column> columns = new ArrayList<>();
                    for (int i = 1; i <= meta.getColumnCount(); i++) {
                        String name = meta.getColumnName(i);
                        if (!name.matches("[a-z][a-z0-9_]*")) {
                            throw new SQLException("Unexpected column");
                        }
                        columns.add(new Column(name, meta.getColumnTypeName(i)));
                    }
                    String names = String.join(",", columns.stream().map(c -> "[" + c.name() + "]").toList());
                    String params = String.join(",", Collections.nCopies(columns.size(), "?"));
                    String lookup = "SELECT " + names + " FROM llp." + table + " WHERE " + key + "=?";
                    String write = "INSERT INTO llp." + table + "(" + names + ") VALUES (" + params + ")";
                    try (var existing = target.prepareStatement(lookup);
                            var insert = target.prepareStatement(write)) {
                        long count = 0;
                        while (rows.next()) {
                            count++;
                            existing.setString(1, rows.getString(key));
                            if (!matches(existing, columns, rows)) {
                                if (verifyOnly) {
                                    throw new SQLException("Missing row in " + table);
                                }
                                for (int i = 0; i < columns.size(); i++) {
                                    insert.setObject(i + 1, columns.get(i).value(rows, i + 1));
                                }
                                insert.executeUpdate();
                                inserted++;
                            }
                        }
                        try (var query = target.createStatement();
                                var total = query.executeQuery("SELECT COUNT_BIG(*) FROM llp." + table)) {
                            if (!total.next() || total.getLong(1) != count) {
                                throw new SQLException("Unexpected row count in " + table);
                            }
                        }
                    }
                }
            }
        }
        return inserted;
    }

    private static boolean matches(PreparedStatement query, List<Column> columns, ResultSet source)
            throws SQLException {
        try (var target = query.executeQuery()) {
            if (!target.next()) {
                return false;
            }
            if (!MessageDigest.isEqual(digest(columns, source), digest(columns, target))) {
                throw new SQLException("Conflicting row in laboratory snapshot");
            }
            return true;
        }
    }

    private static byte[] digest(List<Column> columns, ResultSet row) throws SQLException {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (int i = 0; i < columns.size(); i++) {
                Object value = columns.get(i).value(row, i + 1);
                byte[] bytes = value == null ? new byte[0] : value.toString().getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(4).putInt(value == null ? -1 : bytes.length).array());
                digest.update(bytes);
            }
            return digest.digest();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
