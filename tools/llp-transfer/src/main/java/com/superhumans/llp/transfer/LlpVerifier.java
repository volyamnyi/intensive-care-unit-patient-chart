package com.superhumans.llp.transfer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Independent read-only comparison of the source snapshot and the SQL Server target. */
final class LlpVerifier {
    private static final int CHUNK = 500;

    record TableReport(String table, long sourceRows, long targetRows, long sourceKeys,
                       long targetKeys, long missing, long extra, long fieldDiff) {
    }

    record Result(boolean passed, long discrepancies, long sourceRows, long targetRows,
                  List<TableReport> tables, Map<String, String> checks, String evidencePath) {
    }

    private record ForeignKey(String child, String column, String parent) {
    }

    private static final List<ForeignKey> FOREIGN_KEYS = List.of(
            new ForeignKey("prescription_items", "list_id", "prescription_lists"),
            new ForeignKey("prescription_item_days", "item_id", "prescription_items"),
            new ForeignKey("prescription_day_parts", "day_id", "prescription_item_days"),
            new ForeignKey("prescription_executions", "day_part_id", "prescription_day_parts"),
            new ForeignKey("prescription_signatures", "item_id", "prescription_items"),
            new ForeignKey("vital_sign_lists", "prescription_list_id", "prescription_lists"),
            new ForeignKey("vital_sign_days", "vital_list_id", "vital_sign_lists"),
            new ForeignKey("vital_sign_entries", "day_id", "vital_sign_days"));

    private final SourceSnapshot source;
    private final SourceSnapshot core;
    private final TargetDatabase target;

    LlpVerifier(SourceSnapshot source, SourceSnapshot core, TargetDatabase target) {
        this.source = source;
        this.core = core;
        this.target = target;
    }

    Result verify(Path evidenceDirectory) {
        try {
            return verifyInternal(evidenceDirectory);
        } catch (SQLException failure) {
            throw new TransferException("VERIFY_FAILED", failure);
        }
    }

    private Result verifyInternal(Path evidenceDirectory) throws SQLException {
        Manifest.validateSource(source.connection(), false);
        Manifest.validateSource(core.connection(), true);
        Manifest.validateTarget(target.connection());
        TargetDatabase.Run run = target.findRun();
        if (run == null) {
            throw new TransferException("NO_TRANSFER_RUN");
        }
        if (!"TRANSFERRED".equals(run.status()) && !"VERIFIED".equals(run.status())) {
            throw new TransferException("RUN_NOT_VERIFIABLE");
        }
        var checkpoints = target.loadCheckpoints(run.runId());
        var manifest = Manifest.tables();
        if (checkpoints.size() != manifest.size()) {
            throw new TransferException("INCOMPLETE_CHECKPOINTS");
        }
        for (int i = 0; i < manifest.size(); i++) {
            var checkpoint = checkpoints.get(i);
            if (checkpoint == null || !checkpoint.complete()
                    || !manifest.get(i).name().equals(checkpoint.tableName())) {
                throw new TransferException("INCOMPLETE_CHECKPOINTS");
            }
        }
        if (!Manifest.sha256().equals(run.manifestHash())) {
            throw new TransferException("MANIFEST_MISMATCH");
        }
        if (!Manifest.combineFingerprints(source.fingerprint(), core.fingerprint())
                .equals(run.sourceFingerprint())) {
            throw new TransferException("SOURCE_FINGERPRINT_MISMATCH");
        }
        Map<String, String> checks = new LinkedHashMap<>();
        List<TableReport> tables = new ArrayList<>();
        try (Evidence evidence = Evidence.create(evidenceDirectory, run.runId())) {
            long discrepancies = 0;
            long sourceRows = 0;
            long targetRows = 0;
            for (Manifest.Table table : Manifest.tables()) {
                TableReport report = verifyTable(table, evidence);
                tables.add(report);
                sourceRows += report.sourceRows();
                targetRows += report.targetRows();
                discrepancies += report.missing() + report.extra() + report.fieldDiff();
            }
            discrepancies += verifyForeignKeys(checks, evidence);
            discrepancies += verifyBusinessRules(checks, evidence);
            discrepancies += verifyOutbox(checks, evidence);
            discrepancies += verifyCatalog(checks, evidence);
            discrepancies += verifyConstraints(checks, evidence);
            target.recordVerification(run.runId(), sourceRows, targetRows, discrepancies);
            if (discrepancies == 0) {
                evidence.close();
                discard(evidence.path());
                return new Result(true, 0, sourceRows, targetRows, tables, checks, null);
            }
            evidence.close();
            return new Result(false, discrepancies, sourceRows, targetRows, tables, checks,
                    evidence.path().toString());
        }
    }

    private static void discard(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // A leftover empty evidence file is harmless.
        }
    }

    private TableReport verifyTable(Manifest.Table table, Evidence evidence) {
        Connection sourceConnection = table.catalogMetadata() ? core.connection() : source.connection();
        long sourceRows = count(sourceConnection, table, false);
        long targetRows = count(target.connection(), table, true);
        Set<String> sourceKeys = keys(sourceConnection, table, false);
        Set<String> targetKeys = keys(target.connection(), table, true);
        Set<String> missing = new HashSet<>(sourceKeys);
        missing.removeAll(targetKeys);
        Set<String> extra = new HashSet<>(targetKeys);
        extra.removeAll(sourceKeys);
        for (String key : missing) {
            evidence.write("table=" + table.name() + "|key=" + key + "|column=-|reason=missing_in_target");
        }
        for (String key : extra) {
            evidence.write("table=" + table.name() + "|key=" + key + "|column=-|reason=extra_in_target");
        }
        List<String> common = new ArrayList<>(sourceKeys);
        common.retainAll(targetKeys);
        Collections.sort(common);
        long fieldDiff = 0;
        for (int start = 0; start < common.size(); start += CHUNK) {
            List<String> chunk = common.subList(start, Math.min(start + CHUNK, common.size()));
            Map<String, List<Object>> sourceRowsByKey = rows(sourceConnection, table, chunk, false);
            Map<String, List<Object>> targetRowsByKey = rows(target.connection(), table, chunk, true);
            for (String key : chunk) {
                List<Object> sourceRow = sourceRowsByKey.get(key);
                List<Object> targetRow = targetRowsByKey.get(key);
                if (sourceRow == null || targetRow == null) {
                    fieldDiff++;
                    evidence.write("table=" + table.name() + "|key=" + key + "|column=-|reason=row_missing");
                    continue;
                }
                for (int i = 0; i < table.columns().size(); i++) {
                    if (!VerifyValues.equal(table.columns().get(i), sourceRow.get(i), targetRow.get(i))) {
                        fieldDiff++;
                        evidence.write("table=" + table.name() + "|key=" + key + "|column="
                                + table.columns().get(i).name() + "|reason=value_diff");
                        break;
                    }
                }
            }
        }
        return new TableReport(table.name(), sourceRows, targetRows, sourceKeys.size(),
                targetKeys.size(), missing.size(), extra.size(), fieldDiff);
    }

    private long count(Connection connection, Manifest.Table table, boolean target) {
        String sql = target ? "SELECT COUNT_BIG(*) FROM " + table.targetTable()
                : table.catalogMetadata()
                        ? "SELECT COUNT(*) FROM public.system_settings WHERE key=?"
                        : "SELECT COUNT(*) FROM " + table.sourceTable();
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            if (!target && table.catalogMetadata()) {
                query.setString(1, Manifest.CATALOG_KEY);
            }
            try (ResultSet rows = query.executeQuery()) {
                return rows.next() ? rows.getLong(1) : 0;
            }
        } catch (SQLException failure) {
            throw new TransferException("VERIFY_COUNT_FAILED: " + table.name(), failure);
        }
    }

    private Set<String> keys(Connection connection, Manifest.Table table, boolean target) {
        String keyColumn = target ? table.targetKey() : table.sourceKey();
        String sql;
        if (target) {
            sql = "SELECT " + keyColumn + " FROM " + table.targetTable();
        } else if (table.catalogMetadata()) {
            sql = "SELECT key FROM public.system_settings WHERE key=?";
        } else {
            sql = "SELECT " + keyColumn + " FROM " + table.sourceTable();
        }
        Set<String> keys = new HashSet<>();
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            if (!target && table.catalogMetadata()) {
                query.setString(1, Manifest.CATALOG_KEY);
            }
            query.setFetchSize(1024);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    String text = rows.getString(1);
                    keys.add(table.keyKind() == Manifest.Kind.UUID
                            ? java.util.UUID.fromString(text.trim()).toString() : text);
                }
            }
        } catch (SQLException failure) {
            throw new TransferException("VERIFY_KEYS_FAILED: " + table.name(), failure);
        }
        return keys;
    }

    private Map<String, List<Object>> rows(Connection connection, Manifest.Table table,
            List<String> keys, boolean target) {
        String columns = String.join(",", table.columns().stream().map(Manifest.Column::name).toList());
        String sql;
        if (target) {
            sql = "SELECT " + columns + " FROM " + table.targetTable() + " WHERE "
                    + table.targetKey() + " IN (" + placeholders(keys.size()) + ")";
        } else if (table.catalogMetadata()) {
            sql = "SELECT key AS setting_key, value AS setting_value FROM public.system_settings"
                    + " WHERE key IN (" + placeholders(keys.size()) + ")";
        } else {
            sql = "SELECT " + columns + " FROM " + table.sourceTable() + " WHERE "
                    + table.sourceKey() + " IN (" + uuidPlaceholders(table, keys.size()) + ")";
        }
        Map<String, List<Object>> result = new TreeMap<>();
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            for (int i = 0; i < keys.size(); i++) {
                query.setString(i + 1, keys.get(i));
            }
            query.setFetchSize(CHUNK);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    List<Object> row = VerifyValues.read(rows, table);
                    result.put(VerifyValues.key(table, row), row);
                }
            }
        } catch (SQLException failure) {
            throw new TransferException("VERIFY_ROWS_FAILED: " + table.name(), failure);
        }
        return result;
    }

    private long verifyForeignKeys(Map<String, String> checks, Evidence evidence) {
        long sourceOrphans = 0;
        long targetOrphans = 0;
        for (ForeignKey key : FOREIGN_KEYS) {
            sourceOrphans += count(source.connection(), "SELECT COUNT(*) FROM public." + key.child()
                    + " c LEFT JOIN public." + key.parent() + " p ON p.id=c." + key.column()
                    + " WHERE c." + key.column() + " IS NOT NULL AND p.id IS NULL");
            targetOrphans += count(target.connection(), "SELECT COUNT_BIG(*) FROM llp." + key.child()
                    + " c LEFT JOIN llp." + key.parent() + " p ON p.id=c." + key.column()
                    + " WHERE c." + key.column() + " IS NOT NULL AND p.id IS NULL");
        }
        checks.put("fk_orphans", "source=" + sourceOrphans + " target=" + targetOrphans);
        long discrepancies = sourceOrphans == targetOrphans ? 0 : 1;
        if (targetOrphans > 0) {
            discrepancies++;
        }
        if (discrepancies > 0) {
            evidence.write("check=fk_orphans|source=" + sourceOrphans + "|target=" + targetOrphans);
        }
        return discrepancies;
    }

    private long verifyBusinessRules(Map<String, String> checks, Evidence evidence) {
        long sourceActive = count(source.connection(), """
                SELECT COUNT(*) FROM (
                    SELECT patient_id FROM public.prescription_lists
                    WHERE is_deleted=false AND status <> 'Finished'
                    GROUP BY patient_id HAVING COUNT(*) > 1) x
                """);
        long targetActive = count(target.connection(), """
                SELECT COUNT_BIG(*) FROM (
                    SELECT patient_id FROM llp.prescription_lists
                    WHERE is_deleted=0 AND status <> N'Finished' COLLATE Latin1_General_100_BIN2
                    GROUP BY patient_id HAVING COUNT(*) > 1) x
                """);
        long sourcePeriods = count(source.connection(), """
                SELECT COUNT(*) FROM (
                    SELECT day_id, period FROM public.prescription_day_parts
                    WHERE is_deleted=false GROUP BY day_id, period HAVING COUNT(*) > 1) x
                """);
        long targetPeriods = count(target.connection(), """
                SELECT COUNT_BIG(*) FROM (
                    SELECT day_id, period FROM llp.prescription_day_parts
                    WHERE is_deleted=0 GROUP BY day_id, period HAVING COUNT(*) > 1) x
                """);
        long sourceGaps = count(source.connection(), """
                SELECT COUNT(*) FROM public.prescription_items i
                LEFT JOIN public.drug_interaction_drugs d ON d.atc_code=i.medicine_atc_code
                WHERE i.medicine_atc_code IS NOT NULL AND btrim(i.medicine_atc_code) <> ''
                  AND d.id IS NULL
                """);
        long targetGaps = count(target.connection(), """
                SELECT COUNT_BIG(*) FROM llp.prescription_items i
                LEFT JOIN llp.drug_interaction_drugs d
                  ON d.atc_code=i.medicine_atc_code COLLATE Latin1_General_100_BIN2
                WHERE i.medicine_atc_code IS NOT NULL
                  AND LTRIM(RTRIM(i.medicine_atc_code)) <> N'' COLLATE Latin1_General_100_BIN2
                  AND d.id IS NULL
                """);
        long sourceOrder = count(source.connection(),
                "SELECT COUNT(*) FROM public.drug_interaction_pairs WHERE drug_a_atc >= drug_b_atc");
        long targetOrder = count(target.connection(),
                "SELECT COUNT_BIG(*) FROM llp.drug_interaction_pairs WHERE drug_a_atc >= drug_b_atc");
        checks.put("duplicate_active_lists", "source=" + sourceActive + " target=" + targetActive);
        checks.put("duplicate_live_periods", "source=" + sourcePeriods + " target=" + targetPeriods);
        checks.put("dictionary_gaps", "source=" + sourceGaps + " target=" + targetGaps);
        checks.put("atc_order_violations", "source=" + sourceOrder + " target=" + targetOrder);
        long discrepancies = 0;
        if (sourceActive != targetActive) {
            discrepancies++;
            evidence.write("check=duplicate_active_lists|source=" + sourceActive + "|target=" + targetActive);
        }
        if (sourcePeriods != targetPeriods) {
            discrepancies++;
            evidence.write("check=duplicate_live_periods|source=" + sourcePeriods + "|target=" + targetPeriods);
        }
        if (sourceGaps != targetGaps) {
            discrepancies++;
            evidence.write("check=dictionary_gaps|source=" + sourceGaps + "|target=" + targetGaps);
        }
        if (sourceOrder != targetOrder || targetOrder > 0) {
            discrepancies++;
            evidence.write("check=atc_order_violations|source=" + sourceOrder + "|target=" + targetOrder);
        }
        return discrepancies;
    }

    private long verifyOutbox(Map<String, String> checks, Evidence evidence) {
        Map<String, Long> sourceStates = states(source.connection(),
                "SELECT relay_status, COUNT(*) FROM public.audit_outbox GROUP BY relay_status");
        Map<String, Long> targetStates = states(target.connection(),
                "SELECT relay_status, COUNT_BIG(*) FROM llp.audit_outbox GROUP BY relay_status");
        long sourceInvalidJson = count(source.connection(),
                "SELECT COUNT(*) FROM public.audit_outbox WHERE payload IS NULL");
        long targetInvalidJson = count(target.connection(),
                "SELECT COUNT_BIG(*) FROM llp.audit_outbox WHERE payload IS NULL OR ISJSON(payload)=0");
        long sourceBadHash = count(source.connection(),
                "SELECT COUNT(*) FROM public.audit_outbox WHERE payload_hash IS NULL"
                        + " OR char_length(rtrim(payload_hash)) <> 64");
        long targetBadHash = count(target.connection(),
                "SELECT COUNT_BIG(*) FROM llp.audit_outbox WHERE payload_hash IS NULL"
                        + " OR LEN(RTRIM(payload_hash)) <> 64");
        long sourceBadDelivery = count(source.connection(), """
                SELECT COUNT(*) FROM public.audit_outbox
                WHERE (relay_status='DELIVERED' AND delivered_at IS NULL)
                   OR (relay_status <> 'DELIVERED' AND delivered_at IS NOT NULL)
                """);
        long targetBadDelivery = count(target.connection(), """
                SELECT COUNT_BIG(*) FROM llp.audit_outbox
                WHERE (relay_status=N'DELIVERED' COLLATE Latin1_General_100_BIN2 AND delivered_at IS NULL)
                   OR (relay_status <> N'DELIVERED' COLLATE Latin1_General_100_BIN2 AND delivered_at IS NOT NULL)
                """);
        long sourceNegativeAttempts = count(source.connection(),
                "SELECT COUNT(*) FROM public.audit_outbox WHERE relay_attempts < 0");
        long targetNegativeAttempts = count(target.connection(),
                "SELECT COUNT_BIG(*) FROM llp.audit_outbox WHERE relay_attempts < 0");
        long sourceActiveLeases = count(source.connection(), """
                SELECT COUNT(*) FROM public.audit_outbox
                WHERE relay_status='PROCESSING' AND lease_until > now()
                """);
        long targetActiveLeases = count(target.connection(), """
                SELECT COUNT_BIG(*) FROM llp.audit_outbox
                WHERE relay_status=N'PROCESSING' COLLATE Latin1_General_100_BIN2
                  AND lease_until > SYSDATETIMEOFFSET()
                """);
        checks.put("outbox_states", "source=" + sourceStates + " target=" + targetStates);
        checks.put("outbox_invalid_json", "source=" + sourceInvalidJson + " target=" + targetInvalidJson);
        checks.put("outbox_hash_length", "source=" + sourceBadHash + " target=" + targetBadHash);
        checks.put("outbox_delivery_state", "source=" + sourceBadDelivery + " target=" + targetBadDelivery);
        checks.put("outbox_negative_attempts",
                "source=" + sourceNegativeAttempts + " target=" + targetNegativeAttempts);
        checks.put("outbox_active_leases", "source=" + sourceActiveLeases + " target=" + targetActiveLeases);
        long discrepancies = 0;
        if (targetActiveLeases > sourceActiveLeases) {
            discrepancies++;
            evidence.write("check=outbox_active_leases|source=" + sourceActiveLeases
                    + "|target=" + targetActiveLeases);
        }
        if (!sourceStates.equals(targetStates)) {
            discrepancies++;
            evidence.write("check=outbox_states|source=" + sourceStates + "|target=" + targetStates);
        }
        discrepancies += mismatch(evidence, "outbox_invalid_json", sourceInvalidJson, targetInvalidJson);
        discrepancies += mismatch(evidence, "outbox_hash_length", sourceBadHash, targetBadHash);
        discrepancies += mismatch(evidence, "outbox_delivery_state", sourceBadDelivery, targetBadDelivery);
        discrepancies += mismatch(evidence, "outbox_negative_attempts",
                sourceNegativeAttempts, targetNegativeAttempts);
        return discrepancies;
    }

    private long verifyCatalog(Map<String, String> checks, Evidence evidence) {
        String sourceValue = single(core.connection(),
                "SELECT value FROM public.system_settings WHERE key=?", Manifest.CATALOG_KEY);
        String targetValue = single(target.connection(),
                "SELECT setting_value FROM llp.catalog_metadata WHERE setting_key=?", Manifest.CATALOG_KEY);
        boolean same = java.util.Objects.equals(sourceValue, targetValue);
        checks.put("catalog_import_time", same ? "same" : "different");
        if (!same) {
            evidence.write("check=catalog_import_time|source_present=" + (sourceValue != null)
                    + "|target_present=" + (targetValue != null));
            return 1;
        }
        return 0;
    }

    private long verifyConstraints(Map<String, String> checks, Evidence evidence) {
        long targetForeignKeys = count(target.connection(), """
                SELECT COUNT(*) FROM sys.foreign_keys
                WHERE schema_id=SCHEMA_ID('llp') AND is_disabled=0 AND is_not_trusted=0
                """);
        long targetChecks = count(target.connection(), """
                SELECT COUNT(*) FROM sys.check_constraints
                WHERE schema_id=SCHEMA_ID('llp') AND is_disabled=0 AND is_not_trusted=0
                """);
        long targetFiltered = count(target.connection(), """
                SELECT COUNT(*) FROM sys.indexes
                WHERE object_id=OBJECT_ID('llp.prescription_item_days')
                  AND name='uq_prescription_item_days_item_date' AND has_filter=1 AND is_unique=1
                """);
        long sourceForeignKeys = count(source.connection(), """
                SELECT COUNT(*) FROM pg_constraint
                WHERE contype='f' AND connamespace='public'::regnamespace AND convalidated
                """);
        checks.put("target_fk_constraints", String.valueOf(targetForeignKeys));
        checks.put("target_check_constraints", String.valueOf(targetChecks));
        checks.put("target_filtered_unique", String.valueOf(targetFiltered));
        checks.put("source_fk_constraints", String.valueOf(sourceForeignKeys));
        long discrepancies = 0;
        if (targetForeignKeys != 8 || targetChecks != 4 || targetFiltered != 1) {
            discrepancies++;
            evidence.write("check=target_constraints|fk=" + targetForeignKeys + "|checks=" + targetChecks
                    + "|filtered=" + targetFiltered);
        }
        return discrepancies;
    }

    private static long mismatch(Evidence evidence, String name, long source, long target) {
        // Equal non-zero counts mean that invalid outbox data survived the copy.
        if (source == 0 && target == 0) {
            return 0;
        }
        evidence.write("check=" + name + "|source=" + source + "|target=" + target);
        return 1;
    }

    private long count(Connection connection, String sql) {
        try (PreparedStatement query = connection.prepareStatement(sql);
                ResultSet rows = query.executeQuery()) {
            return rows.next() ? rows.getLong(1) : 0;
        } catch (SQLException failure) {
            throw new TransferException("VERIFY_QUERY_FAILED", failure);
        }
    }

    private String single(Connection connection, String sql, String parameter) {
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            query.setString(1, parameter);
            try (ResultSet rows = query.executeQuery()) {
                return rows.next() ? rows.getString(1) : null;
            }
        } catch (SQLException failure) {
            throw new TransferException("VERIFY_QUERY_FAILED", failure);
        }
    }

    private Map<String, Long> states(Connection connection, String sql) {
        Map<String, Long> states = new TreeMap<>();
        try (PreparedStatement query = connection.prepareStatement(sql);
                ResultSet rows = query.executeQuery()) {
            while (rows.next()) {
                states.put(rows.getString(1), rows.getLong(2));
            }
        } catch (SQLException failure) {
            throw new TransferException("VERIFY_QUERY_FAILED", failure);
        }
        return states;
    }

    private static String placeholders(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }

    private static String uuidPlaceholders(Manifest.Table table, int count) {
        if (table.keyKind() == Manifest.Kind.UUID) {
            return String.join(",", Collections.nCopies(count, "?::uuid"));
        }
        return placeholders(count);
    }
}
