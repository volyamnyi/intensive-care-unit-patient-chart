package com.superhumans.llp.transfer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Explicit column contract shared by the transfer and the independent verifier.
 *
 * <p>The manifest is deliberately not derived from a live database. A change in
 * either schema must be reflected here and in the DBA package first. The
 * transfer validates both connections against this contract before it writes
 * anything.
 */
final class Manifest {
    static final String VERSION = "LLP-TRANSFER-MANIFEST-1";

    enum Kind {
        UUID("uuid", "uniqueidentifier"),
        LONG("bigint", "bigint"),
        INT("integer", "int"),
        BOOL("boolean", "bit"),
        DATE("date", "date"),
        TIMESTAMP("timestamp without time zone", "datetime2"),
        TIMESTAMPTZ("timestamp with time zone", "datetimeoffset"),
        DECIMAL("numeric", "decimal"),
        TEXT("text", "nvarchar"),
        CHAR("character", "char"),
        JSON("jsonb", "nvarchar");

        final String pgType;
        final String targetType;

        Kind(String pgType, String targetType) {
            this.pgType = pgType;
            this.targetType = targetType;
        }
    }

    record Column(String name, Kind kind, int length, int scale) {
        Column {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(kind, "kind");
            if (length < 0 || scale < 0) {
                throw new IllegalArgumentException("Negative manifest size");
            }
        }

        String canonical() {
            return name + ":" + kind.name() + ":" + length + ":" + scale;
        }
    }

    record Table(String name, String sourceTable, String sourceKey, Kind keyKind,
                 String targetTable, String targetKey, List<Column> columns) {
        Table {
            columns = List.copyOf(columns);
            if (columns.isEmpty() || !columns.getFirst().name().equals(targetKey)) {
                throw new IllegalArgumentException("Manifest key must be the first column: " + name);
            }
        }

        boolean catalogMetadata() {
            return "catalog_metadata".equals(name);
        }
    }

    private static final List<Table> TABLES = List.of(
            new Table("prescription_lists", "public.prescription_lists", "id", Kind.UUID,
                    "llp.prescription_lists", "id", List.of(
                    col("id", Kind.UUID),
                    col("patient_id", Kind.LONG),
                    col("hospitalization_id", Kind.UUID),
                    col("department_id", Kind.LONG),
                    col("document_name", Kind.TEXT, 255),
                    col("status", Kind.TEXT, 32),
                    col("editing_user_id", Kind.UUID),
                    col("editing_started_at", Kind.TIMESTAMP),
                    col("created_at", Kind.TIMESTAMP),
                    col("created_by", Kind.LONG),
                    col("updated_at", Kind.TIMESTAMP),
                    col("updated_by", Kind.LONG),
                    col("version", Kind.INT),
                    col("is_deleted", Kind.BOOL))),
            new Table("prescription_items", "public.prescription_items", "id", Kind.UUID,
                    "llp.prescription_items", "id", List.of(
                    col("id", Kind.UUID),
                    col("list_id", Kind.UUID),
                    col("medicine_name", Kind.TEXT, 500),
                    col("medicine_method", Kind.TEXT, 255),
                    col("regime", Kind.TEXT, 255),
                    col("status", Kind.TEXT, 32),
                    col("sort_order", Kind.INT),
                    col("created_at", Kind.TIMESTAMP),
                    col("created_by", Kind.LONG),
                    col("updated_at", Kind.TIMESTAMP),
                    col("updated_by", Kind.LONG),
                    col("version", Kind.INT),
                    col("is_deleted", Kind.BOOL),
                    col("medicine_atc_code", Kind.TEXT, 20),
                    col("medicine_category_id", Kind.LONG),
                    col("medicine_package_name", Kind.TEXT, 255))),
            new Table("prescription_item_days", "public.prescription_item_days", "id", Kind.UUID,
                    "llp.prescription_item_days", "id", List.of(
                    col("id", Kind.UUID),
                    col("item_id", Kind.UUID),
                    col("day_date", Kind.DATE),
                    col("created_at", Kind.TIMESTAMP),
                    col("created_by", Kind.LONG),
                    col("updated_at", Kind.TIMESTAMP),
                    col("updated_by", Kind.LONG),
                    col("version", Kind.INT),
                    col("is_deleted", Kind.BOOL))),
            new Table("prescription_day_parts", "public.prescription_day_parts", "id", Kind.UUID,
                    "llp.prescription_day_parts", "id", List.of(
                    col("id", Kind.UUID),
                    col("day_id", Kind.UUID),
                    col("period", Kind.TEXT, 8),
                    col("dose", Kind.TEXT, 100),
                    col("is_planned", Kind.BOOL),
                    col("is_planned_finished", Kind.BOOL),
                    col("is_completed", Kind.BOOL),
                    col("is_completed_finished", Kind.BOOL),
                    col("doctor_name", Kind.TEXT, 255),
                    col("nurse_name", Kind.TEXT, 255),
                    col("created_at", Kind.TIMESTAMP),
                    col("created_by", Kind.LONG),
                    col("updated_at", Kind.TIMESTAMP),
                    col("updated_by", Kind.LONG),
                    col("version", Kind.INT),
                    col("is_deleted", Kind.BOOL))),
            new Table("prescription_executions", "public.prescription_executions", "id", Kind.UUID,
                    "llp.prescription_executions", "id", List.of(
                    col("id", Kind.UUID),
                    col("day_part_id", Kind.UUID),
                    col("executed_by", Kind.UUID),
                    col("executed_at", Kind.TIMESTAMP),
                    col("actual_dose", Kind.TEXT, 100),
                    col("status", Kind.TEXT, 32),
                    col("requires_2p_auth", Kind.BOOL),
                    col("second_person_id", Kind.UUID),
                    col("comment", Kind.TEXT),
                    col("created_at", Kind.TIMESTAMP),
                    col("created_by", Kind.LONG),
                    col("updated_at", Kind.TIMESTAMP),
                    col("updated_by", Kind.LONG),
                    col("version", Kind.INT),
                    col("is_deleted", Kind.BOOL),
                    col("administered_at", Kind.TIMESTAMP),
                    col("dispensed_at", Kind.TIMESTAMP),
                    col("administered_at_manual", Kind.BOOL))),
            new Table("prescription_signatures", "public.prescription_signatures", "id", Kind.UUID,
                    "llp.prescription_signatures", "id", List.of(
                    col("id", Kind.UUID),
                    col("item_id", Kind.UUID),
                    col("user_id", Kind.UUID),
                    col("role", Kind.TEXT, 32),
                    col("signed_at", Kind.TIMESTAMP),
                    col("hash", Kind.TEXT, 255),
                    col("status", Kind.TEXT, 32),
                    col("created_at", Kind.TIMESTAMP),
                    col("created_by", Kind.LONG),
                    col("updated_at", Kind.TIMESTAMP),
                    col("updated_by", Kind.LONG),
                    col("version", Kind.INT),
                    col("is_deleted", Kind.BOOL))),
            new Table("vital_sign_lists", "public.vital_sign_lists", "id", Kind.UUID,
                    "llp.vital_sign_lists", "id", List.of(
                    col("id", Kind.UUID),
                    col("prescription_list_id", Kind.UUID),
                    col("created_at", Kind.TIMESTAMP),
                    col("created_by", Kind.LONG),
                    col("updated_at", Kind.TIMESTAMP),
                    col("updated_by", Kind.LONG),
                    col("version", Kind.INT),
                    col("is_deleted", Kind.BOOL))),
            new Table("vital_sign_days", "public.vital_sign_days", "id", Kind.UUID,
                    "llp.vital_sign_days", "id", List.of(
                    col("id", Kind.UUID),
                    col("vital_list_id", Kind.UUID),
                    col("day_date", Kind.DATE),
                    col("created_at", Kind.TIMESTAMP),
                    col("created_by", Kind.LONG),
                    col("updated_at", Kind.TIMESTAMP),
                    col("updated_by", Kind.LONG),
                    col("version", Kind.INT),
                    col("is_deleted", Kind.BOOL))),
            new Table("vital_sign_entries", "public.vital_sign_entries", "id", Kind.UUID,
                    "llp.vital_sign_entries", "id", List.of(
                    col("id", Kind.UUID),
                    col("day_id", Kind.UUID),
                    col("period", Kind.TEXT, 8),
                    col("temperature", Kind.DECIMAL, 0, 1),
                    col("systolic_bp", Kind.INT),
                    col("diastolic_bp", Kind.INT),
                    col("spo2", Kind.INT),
                    col("pulse", Kind.INT),
                    col("stool", Kind.TEXT, 50),
                    col("pain_score", Kind.INT),
                    col("created_at", Kind.TIMESTAMP),
                    col("created_by", Kind.LONG),
                    col("updated_at", Kind.TIMESTAMP),
                    col("updated_by", Kind.LONG),
                    col("version", Kind.INT),
                    col("is_deleted", Kind.BOOL))),
            new Table("drug_interaction_drugs", "public.drug_interaction_drugs", "id", Kind.UUID,
                    "llp.drug_interaction_drugs", "id", List.of(
                    col("id", Kind.UUID),
                    col("atc_code", Kind.TEXT, 20),
                    col("source_id", Kind.TEXT, 50),
                    col("generic_en", Kind.TEXT, 500),
                    col("ukrainian_raw", Kind.TEXT, 500),
                    col("confidence", Kind.DECIMAL, 0, 3),
                    col("created_at", Kind.TIMESTAMP),
                    col("created_by", Kind.LONG),
                    col("updated_at", Kind.TIMESTAMP),
                    col("updated_by", Kind.LONG),
                    col("version", Kind.INT),
                    col("is_deleted", Kind.BOOL))),
            new Table("drug_interaction_pairs", "public.drug_interaction_pairs", "id", Kind.UUID,
                    "llp.drug_interaction_pairs", "id", List.of(
                    col("id", Kind.UUID),
                    col("drug_a_atc", Kind.TEXT, 20),
                    col("drug_b_atc", Kind.TEXT, 20),
                    col("severity", Kind.TEXT, 16),
                    col("interaction", Kind.TEXT),
                    col("interaction_id", Kind.TEXT, 100),
                    col("interaction_confidence", Kind.DECIMAL, 0, 3),
                    col("row_hash", Kind.CHAR, 64),
                    col("created_at", Kind.TIMESTAMP),
                    col("created_by", Kind.LONG),
                    col("updated_at", Kind.TIMESTAMP),
                    col("updated_by", Kind.LONG),
                    col("version", Kind.INT),
                    col("is_deleted", Kind.BOOL))),
            new Table("catalog_metadata", "public.system_settings", "key", Kind.TEXT,
                    "llp.catalog_metadata", "setting_key", List.of(
                    col("setting_key", Kind.TEXT, 100),
                    col("setting_value", Kind.TEXT))),
            new Table("audit_outbox", "public.audit_outbox", "audit_id", Kind.UUID,
                    "llp.audit_outbox", "audit_id", List.of(
                    col("audit_id", Kind.UUID),
                    col("payload", Kind.JSON),
                    col("payload_hash", Kind.CHAR, 64),
                    col("created_at", Kind.TIMESTAMPTZ),
                    col("relay_status", Kind.TEXT, 16),
                    col("relay_attempts", Kind.INT),
                    col("next_attempt_at", Kind.TIMESTAMPTZ),
                    col("lease_until", Kind.TIMESTAMPTZ),
                    col("delivered_at", Kind.TIMESTAMPTZ),
                    col("last_error_code", Kind.TEXT, 100))));

    static final String CATALOG_KEY = "drug_interactions.last_import_at";

    private Manifest() {
    }

    static List<Table> tables() {
        return TABLES;
    }

    static String canonical() {
        StringBuilder text = new StringBuilder(VERSION).append('\n');
        for (int i = 0; i < TABLES.size(); i++) {
            Table table = TABLES.get(i);
            text.append(String.format(Locale.ROOT, "%03d|%s|%s|%s|%s|%s|%s",
                            i, table.name(), table.sourceTable(), table.sourceKey(),
                            table.keyKind().name(), table.targetTable(), table.targetKey()))
                    .append('|');
            List<String> columns = new ArrayList<>();
            for (Column column : table.columns()) {
                columns.add(column.canonical());
            }
            text.append(String.join(",", columns)).append('\n');
        }
        text.append("catalog_key=").append(CATALOG_KEY).append('\n');
        return text.toString();
    }

    static String sha256() {
        try {
            return hex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static String combineFingerprints(String medication, String core) {
        return sha256Text(medication + "|" + core);
    }

    private static String sha256Text(String text) {
        try {
            return hex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static String hex(byte[] bytes) {
        StringBuilder text = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            text.append(Character.forDigit((value >> 4) & 0xf, 16));
            text.append(Character.forDigit(value & 0xf, 16));
        }
        return text.toString();
    }

    static void validateSource(Connection source, boolean coreOnly) {
        try {
            Map<String, Map<String, SourceColumn>> catalog = new HashMap<>();
            try (PreparedStatement query = source.prepareStatement("""
                    SELECT table_name, column_name, data_type, character_maximum_length, numeric_scale
                    FROM information_schema.columns
                    WHERE table_schema='public'
                    """)) {
                try (ResultSet rows = query.executeQuery()) {
                    while (rows.next()) {
                        int length = rows.getInt(4);
                        if (rows.wasNull()) {
                            length = -1;
                        }
                        int scale = rows.getInt(5);
                        if (rows.wasNull()) {
                            scale = -1;
                        }
                        catalog.computeIfAbsent(rows.getString(1), key -> new HashMap<>())
                                .put(rows.getString(2), new SourceColumn(rows.getString(3), length, scale));
                    }
                }
            }
            for (Table table : TABLES) {
                if (table.catalogMetadata()) {
                    if (!coreOnly) {
                        continue;
                    }
                    validateSourceColumn(catalog, "system_settings", "key", Kind.TEXT, 100, 0);
                    validateSourceColumn(catalog, "system_settings", "value", Kind.TEXT, 0, 0);
                    continue;
                }
                if (coreOnly) {
                    continue;
                }
                String relation = table.sourceTable().substring("public.".length());
                Map<String, SourceColumn> columns = catalog.get(relation);
                if (columns == null) {
                    throw new TransferException("SOURCE_SCHEMA_MISMATCH: " + table.name());
                }
                for (Column column : table.columns()) {
                    SourceColumn actual = columns.get(column.name());
                    if (actual == null) {
                        throw new TransferException("SOURCE_SCHEMA_MISMATCH: "
                                + table.name() + "." + column.name());
                    }
                    validateSourceType(table.name(), column, actual);
                }
            }
        } catch (SQLException failure) {
            throw new TransferException("SOURCE_SCHEMA_UNAVAILABLE", failure);
        }
    }

    private static void validateSourceColumn(Map<String, Map<String, SourceColumn>> catalog,
            String relation, String name, Kind kind, int length, int scale) {
        SourceColumn actual = catalog.getOrDefault(relation, Map.of()).get(name);
        if (actual == null) {
            throw new TransferException("SOURCE_SCHEMA_MISMATCH: " + relation + "." + name);
        }
        validateSourceType(relation, new Column(name, kind, length, scale), actual);
    }

    private static void validateSourceType(String relation, Column column, SourceColumn actual) {
        String expected = switch (column.kind()) {
            case TEXT -> column.length() == 0 ? "text" : "character varying";
            case CHAR -> "character";
            case JSON -> "jsonb";
            default -> column.kind().pgType;
        };
        if (!expected.equals(actual.type())) {
            throw new TransferException("SOURCE_SCHEMA_MISMATCH: " + relation + "." + column.name());
        }
        if (column.kind() == Kind.TEXT && column.length() > 0 && actual.length() != column.length()) {
            throw new TransferException("SOURCE_SCHEMA_MISMATCH: " + relation + "." + column.name());
        }
        if (column.kind() == Kind.CHAR && actual.length() != column.length()) {
            throw new TransferException("SOURCE_SCHEMA_MISMATCH: " + relation + "." + column.name());
        }
        if (column.kind() == Kind.DECIMAL && actual.scale() != column.scale()) {
            throw new TransferException("SOURCE_SCHEMA_MISMATCH: " + relation + "." + column.name());
        }
    }

    static void validateTarget(Connection target) {
        try {
            Map<String, Map<String, TargetColumn>> catalog = new HashMap<>();
            try (PreparedStatement query = target.prepareStatement("""
                    SELECT t.name, c.name, TYPE_NAME(c.user_type_id), c.max_length, c.scale
                    FROM sys.tables t JOIN sys.columns c ON t.object_id=c.object_id
                    WHERE t.schema_id=SCHEMA_ID('llp')
                    """)) {
                try (ResultSet rows = query.executeQuery()) {
                    while (rows.next()) {
                        catalog.computeIfAbsent(rows.getString(1), key -> new HashMap<>())
                                .put(rows.getString(2), new TargetColumn(rows.getString(3),
                                        rows.getInt(4), rows.getInt(5)));
                    }
                }
            }
            for (Table table : TABLES) {
                String relation = table.targetTable().substring("llp.".length());
                Map<String, TargetColumn> columns = catalog.get(relation);
                if (columns == null) {
                    throw new TransferException("TARGET_SCHEMA_MISMATCH: " + table.name());
                }
                for (Column column : table.columns()) {
                    TargetColumn actual = columns.get(column.name());
                    if (actual == null) {
                        throw new TransferException("TARGET_SCHEMA_MISMATCH: "
                                + table.name() + "." + column.name());
                    }
                    if (!column.kind().targetType.equals(actual.type())) {
                        throw new TransferException("TARGET_SCHEMA_MISMATCH: "
                                + table.name() + "." + column.name());
                    }
                    if ((column.kind() == Kind.TEXT || column.kind() == Kind.JSON)
                            && column.length() > 0 && actual.bytes() != column.length() * 2) {
                        throw new TransferException("TARGET_SCHEMA_MISMATCH: "
                                + table.name() + "." + column.name());
                    }
                    if (column.kind() == Kind.JSON && actual.bytes() != -1) {
                        throw new TransferException("TARGET_SCHEMA_MISMATCH: " + table.name());
                    }
                    if (column.kind() == Kind.CHAR && actual.bytes() != column.length()) {
                        throw new TransferException("TARGET_SCHEMA_MISMATCH: "
                                + table.name() + "." + column.name());
                    }
                    if ((column.kind() == Kind.TIMESTAMP || column.kind() == Kind.TIMESTAMPTZ)
                            && actual.scale() != 6) {
                        throw new TransferException("TARGET_SCHEMA_MISMATCH: "
                                + table.name() + "." + column.name());
                    }
                    if (column.kind() == Kind.DECIMAL && actual.scale() != column.scale()) {
                        throw new TransferException("TARGET_SCHEMA_MISMATCH: "
                                + table.name() + "." + column.name());
                    }
                }
            }
        } catch (SQLException failure) {
            throw new TransferException("TARGET_SCHEMA_UNAVAILABLE", failure);
        }
    }

    private record SourceColumn(String type, int length, int scale) {
    }

    private record TargetColumn(String type, int bytes, int scale) {
    }

    private static Column col(String name, Kind kind) {
        return new Column(name, kind, 0, 0);
    }

    private static Column col(String name, Kind kind, int length) {
        return new Column(name, kind, length, 0);
    }

    private static Column col(String name, Kind kind, int unused, int scale) {
        return new Column(name, kind, 0, scale);
    }
}
