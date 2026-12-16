package com.superhumans.llp.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Opt-in rehearsal against the isolated Docker lab. Never touches a corporate endpoint. */
@EnabledIfSystemProperty(named = "llp.lab", matches = "true")
class LlpTransferLabTest {
    private static final String SOURCE_URL = "jdbc:postgresql://127.0.0.1:15433/";
    private static final String TARGET_URL = "jdbc:sqlserver://127.0.0.1:11433;"
            + "databaseName=LLPLab;encrypt=true;trustServerCertificate=true";

    @BeforeEach
    void prepare() throws Exception {
        requireEnvironment();
        try (Connection target = target()) {
            executeScript(target, resource("target-clean.sql"));
        }
        try (Connection source = source("llp_fixture")) {
            source.setAutoCommit(false);
            try {
                executeScript(source, resource("lab-seed.sql"));
                source.commit();
            } catch (SQLException failure) {
                source.rollback();
                throw failure;
            }
        }
        try (Connection core = source("lab_core")) {
            execute(core, """
                    INSERT INTO system_settings
                        (id, created_at, created_by, updated_at, updated_by, version,
                         is_deleted, key, value, description)
                    VALUES (gen_random_uuid(), now(), 0, now(), 0, 0, false,
                        'drug_interactions.last_import_at', '2026-12-15T12:00:00.123456', 'test')
                    ON CONFLICT (key) DO UPDATE SET value=EXCLUDED.value
                    """);
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        try (Connection target = target()) {
            executeScript(target, resource("target-clean.sql"));
        }
        try (Connection source = source("llp_fixture")) {
            execute(source, """
                    TRUNCATE public.prescription_lists, public.prescription_items,
                        public.prescription_item_days, public.prescription_day_parts,
                        public.prescription_executions, public.prescription_signatures,
                        public.vital_sign_lists, public.vital_sign_days,
                        public.vital_sign_entries, public.drug_interaction_drugs,
                        public.drug_interaction_pairs, public.audit_outbox
                    """);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "llp.scale", matches = "true")
    void aProfileSizedTransferAndVerify() throws Exception {
        try (Connection source = source("llp_fixture")) {
            executeScript(source, resource("lab-scale.sql"));
        }
        long started = System.nanoTime();
        assertEquals(0, cli("transfer"));
        long transferMs = (System.nanoTime() - started) / 1_000_000;
        started = System.nanoTime();
        assertEquals(0, cli("verify"));
        long verifyMs = (System.nanoTime() - started) / 1_000_000;
        assertTrue(count(target(), "SELECT COUNT_BIG(*) FROM llp.prescription_lists") > 400);
        assertTrue(count(target(), "SELECT COUNT_BIG(*) FROM llp.prescription_items") > 600);
        assertTrue(count(target(), "SELECT COUNT_BIG(*) FROM llp.prescription_item_days") > 13_000);
        assertTrue(count(target(), "SELECT COUNT_BIG(*) FROM llp.prescription_day_parts") > 53_000);
        assertTrue(count(target(), "SELECT COUNT_BIG(*) FROM llp.audit_outbox") > 5_600);
        System.out.println("scale transfer_ms=" + transferMs + " verify_ms=" + verifyMs);
    }

    @Test
    void fullCycleIsIdempotentAndVerified() throws Exception {
        assertEquals(0, cli("transfer"));
        assertEquals("TRANSFERRED", runStatus());
        long lists = count(target(), "SELECT COUNT_BIG(*) FROM llp.prescription_lists");
        assertEquals(0, cli("transfer"));
        assertEquals(lists, count(target(), "SELECT COUNT_BIG(*) FROM llp.prescription_lists"));
        assertEquals(0, cli("verify"));
        assertEquals("VERIFIED", runStatus());
        assertEquals(0, cli("verify"));
    }

    @Test
    void identicalInvalidDeliveryStateCannotPassVerification() throws Exception {
        try (Connection source = source("llp_fixture")) {
            execute(source, "UPDATE public.audit_outbox SET delivered_at=NULL WHERE relay_status='DELIVERED'");
        }
        assertEquals(0, cli("transfer"));
        assertEquals(2, cli("verify"));
        assertEquals("FAILED", runStatus());
    }

    @Test
    void interruptedAfterCommitResumesFromCheckpoint() throws Exception {
        Child interrupted = child("transfer", 3, -1);
        assertNotEquals(0, interrupted.exit(), interrupted.output());
        assertEquals("RUNNING", runStatus());
        assertEquals(1, cli("verify"));
        assertEquals("RUNNING", runStatus());
        assertTrue(count(target(),
                "SELECT COUNT_BIG(*) FROM llp_transfer.transfer_checkpoint") > 0);
        assertEquals(0, child("transfer", -1, -1).exit());
        assertEquals(0, cli("verify"));
        assertEquals("VERIFIED", runStatus());
    }

    @Test
    void incompleteJournalCannotCertifyMatchingRows() throws Exception {
        assertEquals(0, cli("transfer"));
        try (Connection connection = target()) {
            execute(connection, "UPDATE llp_transfer.transfer_checkpoint SET is_complete=0 WHERE ordinal=0");
            assertEquals(1, cli("verify"));
            assertEquals(0, count(connection, "SELECT COUNT_BIG(*) FROM llp_transfer.transfer_verification"));
        }
        assertEquals("TRANSFERRED", runStatus());
    }

    @Test
    void failureBeforeCommitLeavesNoBatchOrCursor() throws Exception {
        Child interrupted = child("transfer", -1, 0);
        assertNotEquals(0, interrupted.exit(), interrupted.output());
        assertEquals(0, count(target(), "SELECT COUNT_BIG(*) FROM llp.prescription_lists"));
        assertEquals(0, count(target(), "SELECT COUNT_BIG(*) FROM llp_transfer.transfer_checkpoint"));
        assertEquals(0, child("transfer", -1, -1).exit());
        assertEquals(0, cli("verify"));
    }

    @Test
    void identicalTargetRowsAreSkippedAfterCheckpointReset() throws Exception {
        Child interrupted = child("transfer", 0, -1);
        assertNotEquals(0, interrupted.exit(), interrupted.output());
        assertEquals(2, count(target(), "SELECT COUNT_BIG(*) FROM llp.prescription_lists"));
        execute(target(), """
                UPDATE llp_transfer.transfer_checkpoint
                SET last_key=NULL, last_row_digest=NULL, rows_seen=0, rows_inserted=0, is_complete=0
                WHERE table_name='prescription_lists'
                """);
        assertEquals(0, cli("transfer"));
        assertEquals(2, count(target(), "SELECT COUNT_BIG(*) FROM llp.prescription_lists"));
        assertEquals(0, cli("verify"));
    }

    @Test
    void changedCursorRowStopsResume() throws Exception {
        Child interrupted = child("transfer", 2, -1);
        assertNotEquals(0, interrupted.exit(), interrupted.output());
        String cursor = string(target(), """
                SELECT last_key FROM llp_transfer.transfer_checkpoint
                WHERE table_name='prescription_items' AND is_complete=0
                """);
        assertNotNull(cursor);
        try (Connection source = source("llp_fixture");
                PreparedStatement update = source.prepareStatement("""
                        UPDATE public.prescription_items SET medicine_name='Змінено' WHERE id=?::uuid
                        """)) {
            update.setString(1, cursor);
            assertEquals(1, update.executeUpdate());
        }
        assertEquals(1, cli("transfer"));
        try (Connection source = source("llp_fixture");
                PreparedStatement restore = source.prepareStatement("""
                        UPDATE public.prescription_items SET medicine_name='Парацетамол' WHERE id=?::uuid
                        """)) {
            restore.setString(1, cursor);
            assertEquals(1, restore.executeUpdate());
        }
        assertEquals(0, cli("transfer"));
        assertEquals(0, cli("verify"));
    }

    @Test
    void tamperedFieldAndReorderedPayloadAreDetected() throws Exception {
        assertEquals(0, cli("transfer"));
        assertEquals(0, cli("verify"));
        execute(target(), "UPDATE llp.prescription_lists SET version=version+1 WHERE patient_id=1001");
        assertEquals(2, cli("verify"));
        assertEquals("FAILED", runStatus());

        resetTarget();
        assertEquals(0, cli("transfer"));
        assertEquals(0, cli("verify"));
        execute(target(), """
                UPDATE llp.audit_outbox
                SET payload=N'{"a":{"b":2},"z":1,"auditId":"a0000000-0000-0000-0000-000000000001"}'
                WHERE audit_id='a0000000-0000-0000-0000-000000000001'
                """);
        assertEquals(2, cli("verify"));
    }

    @Test
    void changedForeignKeyAndMissingRowAreDetected() throws Exception {
        assertEquals(0, cli("transfer"));
        assertEquals(0, cli("verify"));
        execute(target(), """
                UPDATE llp.prescription_items
                SET list_id='11111111-1111-1111-1111-111111111111'
                WHERE id='44444444-4444-4444-4444-444444444444'
                """);
        assertEquals(2, cli("verify"));

        resetTarget();
        assertEquals(0, cli("transfer"));
        assertEquals(0, cli("verify"));
        execute(target(), """
                DELETE FROM llp.vital_sign_entries
                WHERE id='ffffffff-3333-3333-3333-333333333331'
                """);
        assertEquals(2, cli("verify"));
    }

    @Test
    void utf16LengthOverflowAbortsTheBatch() throws Exception {
        String oversized = "😀".repeat(300);
        try (Connection source = source("llp_fixture");
                PreparedStatement update = source.prepareStatement("""
                        UPDATE public.prescription_items SET medicine_name=? WHERE id=?::uuid
                        """)) {
            update.setString(1, oversized);
            update.setString(2, "44444444-4444-4444-4444-444444444444");
            assertEquals(1, update.executeUpdate());
        }
        assertEquals(1, cli("transfer"));
        assertEquals(0, count(target(), "SELECT COUNT_BIG(*) FROM llp.prescription_items"));
        assertEquals("RUNNING", runStatus());
        try (Connection source = source("llp_fixture");
                PreparedStatement restore = source.prepareStatement("""
                        UPDATE public.prescription_items SET medicine_name='Парацетамол' WHERE id=?::uuid
                        """)) {
            restore.setString(1, "44444444-4444-4444-4444-444444444444");
            assertEquals(1, restore.executeUpdate());
        }
        assertEquals(0, cli("transfer"));
        assertEquals(0, cli("verify"));
    }

    @Test
    void preExistingTargetRowIsRefusedInsteadOfOverwritten() throws Exception {
        execute(target(), """
                INSERT INTO llp.prescription_lists(id, patient_id, status, version)
                VALUES ('11111111-1111-1111-1111-111111111111', 1001, 'Saved', 999)
                """);
        assertEquals(1, cli("transfer"));
        assertEquals(1, count(target(), "SELECT COUNT_BIG(*) FROM llp.prescription_lists"));
        assertEquals(0, count(target(),
                "SELECT COUNT_BIG(*) FROM llp_transfer.transfer_checkpoint"));
    }

    @Test
    void conflictingRowAheadOfTheCursorAborts() throws Exception {
        Child interrupted = child("transfer", 3, -1);
        assertNotEquals(0, interrupted.exit(), interrupted.output());
        execute(target(), """
                INSERT INTO llp.prescription_item_days(id, item_id, day_date)
                VALUES ('55555555-5555-5555-5555-555555555555',
                        '33333333-3333-3333-3333-333333333333', '2020-01-01')
                """);
        assertEquals(1, cli("transfer"));
        assertEquals("2020-01-01", string(target(), """
                SELECT CONVERT(varchar(10), day_date, 23) FROM llp.prescription_item_days
                WHERE id='55555555-5555-5555-5555-555555555555'
                """));
        resetTarget();
        assertEquals(0, cli("transfer"));
        assertEquals(0, cli("verify"));
    }

    @Test
    void changedSourceFingerprintIsRejected() throws Exception {
        Child interrupted = child("transfer", 2, -1);
        assertNotEquals(0, interrupted.exit(), interrupted.output());
        execute(target(), """
                UPDATE llp_transfer.transfer_run SET source_fingerprint=REPLICATE('0', 64)
                """);
        assertEquals(1, cli("transfer"));
    }

    @Test
    void batchBoundaryCopiesAllRowsAndVerifies() throws Exception {
        try (Connection source = source("llp_fixture")) {
            execute(source, """
                    INSERT INTO public.prescription_lists(id, patient_id, status)
                    SELECT gen_random_uuid(), 10000 + g, 'Saved'
                    FROM generate_series(1, 501) g
                    """);
        }
        assertEquals(0, cli("transfer"));
        assertEquals(503, count(target(), "SELECT COUNT_BIG(*) FROM llp.prescription_lists"));
        assertEquals(0, cli("verify"));
    }

    @Test
    void emptyTableCompletesWithZeroRows() throws Exception {
        try (Connection source = source("llp_fixture")) {
            execute(source, "TRUNCATE public.prescription_signatures");
        }
        assertEquals(0, cli("transfer"));
        assertEquals(0, cli("verify"));
        assertEquals(0, count(target(), "SELECT COUNT_BIG(*) FROM llp.prescription_signatures"));
        assertTrue(booleanValue(target(), """
                SELECT is_complete FROM llp_transfer.transfer_checkpoint
                WHERE table_name='prescription_signatures'
                """));
    }

    @Test
    void targetWithBusinessRowsIsRefusedWithoutARun() throws Exception {
        execute(target(), """
                INSERT INTO llp.prescription_lists(id, patient_id, status, version)
                VALUES ('11111111-1111-1111-1111-111111111111', 1001, 'Saved', 0)
                """);
        assertEquals(1, cli("transfer"));
        assertEquals("none", runStatus());
    }

    private void resetTarget() throws Exception {
        try (Connection target = target()) {
            executeScript(target, resource("target-clean.sql"));
        }
    }

    private int cli(String command) {
        return new TransferCli().run(new String[]{command});
    }

    private Child child(String command, int failAfter, int failBefore) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin",
                isWindows() ? "java.exe" : "java").toString();
        String classpath = System.getProperty("surefire.test.class.path",
                System.getProperty("java.class.path"));
        List<String> arguments = new ArrayList<>(List.of(java, "-Duser.timezone=Europe/Kyiv",
                "-Dllp.transfer.test=true", "-cp", classpath,
                TransferCli.class.getName(), command));
        ProcessBuilder builder = new ProcessBuilder(arguments);
        builder.redirectErrorStream(true);
        builder.environment().remove("LLP_TEST_FAIL_AFTER_COMMITS");
        builder.environment().remove("LLP_TEST_FAIL_BEFORE_COMMIT");
        if (failAfter >= 0) {
            builder.environment().put("LLP_TEST_FAIL_AFTER_COMMITS", String.valueOf(failAfter));
        }
        if (failBefore >= 0) {
            builder.environment().put("LLP_TEST_FAIL_BEFORE_COMMIT", String.valueOf(failBefore));
        }
        Process process = builder.start();
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("Lab child process timed out");
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new Child(process.exitValue(), output);
    }

    private record Child(int exit, String output) {
    }

    private Connection target() throws SQLException {
        Connection connection = DriverManager.getConnection(TARGET_URL,
                required("APP_MIS_DB_USERNAME"), required("APP_MIS_DB_PASSWORD"));
        connection.setAutoCommit(true);
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET QUOTED_IDENTIFIER ON; SET XACT_ABORT ON");
        }
        return connection;
    }

    private Connection source(String database) throws SQLException {
        Connection connection = DriverManager.getConnection(SOURCE_URL + database,
                "llp_fixture", required("LLP_FIXTURE_PASSWORD"));
        connection.setAutoCommit(true);
        return connection;
    }

    private static String resource(String name) throws IOException {
        try (InputStream stream = LlpTransferLabTest.class.getResourceAsStream("/" + name)) {
            if (stream == null) {
                throw new IOException("Missing test resource: " + name);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void executeScript(Connection connection, String script) throws SQLException {
        for (String statement : script.split(";")) {
            String sql = statement.strip();
            if (!sql.isEmpty()) {
                execute(connection, sql);
            }
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static long count(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(sql)) {
            return rows.next() ? rows.getLong(1) : 0;
        }
    }

    private static String string(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(sql)) {
            return rows.next() ? rows.getString(1) : null;
        }
    }

    private static boolean booleanValue(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(sql)) {
            return rows.next() && rows.getBoolean(1);
        }
    }

    private String runStatus() throws SQLException {
        String status = string(target(), "SELECT TOP (1) status FROM llp_transfer.transfer_run");
        return status == null ? "none" : status;
    }

    private static void requireEnvironment() {
        for (String key : List.of("APP_MIS_DB_URL", "APP_MIS_DB_USERNAME", "APP_MIS_DB_PASSWORD",
                "LLP_FIXTURE_PASSWORD", "LLP_SOURCE_URL", "LLP_SOURCE_USERNAME",
                "LLP_SOURCE_PASSWORD", "LLP_CORE_URL", "LLP_CORE_USERNAME", "LLP_CORE_PASSWORD")) {
            Assumptions.assumeTrue(System.getenv(key) != null && !System.getenv(key).isBlank(),
                    "Missing lab environment: " + key);
        }
        Assumptions.assumeTrue(TARGET_URL.equals(System.getenv("APP_MIS_DB_URL")),
                "The rehearsal requires the isolated LLPLab target");
    }

    private static String required(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing lab environment: " + key);
        }
        return value;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }
}
