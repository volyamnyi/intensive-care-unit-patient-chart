package com.superhumans.llp.transfer;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;

/** CLI entry point. Credentials come only from environment variables. */
public final class TransferCli {
    private static final String USAGE = """
            Usage: llp-transfer <transfer|verify|status>
            Target: APP_MIS_DB_URL, APP_MIS_DB_USERNAME, APP_MIS_DB_PASSWORD (lab LLPLab only)
            Source: LLP_SOURCE_URL, LLP_SOURCE_USERNAME, LLP_SOURCE_PASSWORD (llp_fixture)
            Core:   LLP_CORE_URL, LLP_CORE_USERNAME, LLP_CORE_PASSWORD (lab_core)
            Optional: LLP_EVIDENCE_DIR
            """;

    public static void main(String[] args) {
        System.exit(new TransferCli().run(args));
    }

    int run(String[] args) {
        try {
            if (args.length != 1) {
                System.err.print(USAGE);
                return 1;
            }
            return switch (args[0]) {
                case "transfer" -> transfer();
                case "verify" -> verify();
                case "status" -> status();
                default -> {
                    System.err.print(USAGE);
                    yield 1;
                }
            };
        } catch (TransferException failure) {
            System.err.println("ERROR=" + failure.getMessage());
            debug(failure);
            return 1;
        } catch (RuntimeException failure) {
            System.err.println("ERROR=UNEXPECTED");
            debug(failure);
            return 1;
        }
    }

    private int transfer() {
        try (TargetDatabase target = TargetDatabase.open();
                SourceSnapshot source = medicationSource();
                SourceSnapshot core = coreSource()) {
            TransferEngine.Summary summary = new TransferEngine(source, core, target,
                    TestHook.fromEnvironment()).run();
            System.out.println("run=" + summary.runId());
            System.out.println("status=" + summary.status());
            for (TransferEngine.TableSummary table : summary.tables()) {
                System.out.println("table=" + table.table() + " seen=" + table.rowsSeen()
                        + " inserted=" + table.rowsInserted() + " complete=" + table.complete());
            }
            return 0;
        }
    }

    private int verify() {
        try (TargetDatabase target = TargetDatabase.open();
                SourceSnapshot source = medicationSource();
                SourceSnapshot core = coreSource()) {
            Path evidence = evidenceDirectory();
            LlpVerifier.Result result = new LlpVerifier(source, core, target).verify(evidence);
            for (LlpVerifier.TableReport table : result.tables()) {
                System.out.println("table=" + table.table() + " source=" + table.sourceRows()
                        + " target=" + table.targetRows() + " missing=" + table.missing()
                        + " extra=" + table.extra() + " field_diff=" + table.fieldDiff());
            }
            for (Map.Entry<String, String> check : result.checks().entrySet()) {
                System.out.println("check=" + check.getKey() + " " + check.getValue());
            }
            System.out.println("source_rows=" + result.sourceRows() + " target_rows=" + result.targetRows());
            if (!result.passed()) {
                System.out.println("evidence=" + result.evidencePath());
            }
            System.out.println("RESULT=" + (result.passed() ? "PASS" : "FAIL")
                    + " discrepancies=" + result.discrepancies());
            return result.passed() ? 0 : 2;
        }
    }

    private int status() {
        try (TargetDatabase target = TargetDatabase.open()) {
            try {
                TargetDatabase.Run run = target.findRun();
                if (run == null) {
                    System.out.println("run=none");
                    return 0;
                }
                System.out.println("run=" + run.runId());
                System.out.println("status=" + run.status());
                for (TargetDatabase.Checkpoint checkpoint : target.checkpoints(run.runId())) {
                    System.out.println("table=" + checkpoint.tableName() + " seen=" + checkpoint.rowsSeen()
                            + " inserted=" + checkpoint.rowsInserted()
                            + " complete=" + checkpoint.complete());
                }
                return 0;
            } catch (SQLException failure) {
                throw new TransferException("STATUS_FAILED", failure);
            }
        }
    }

    private static SourceSnapshot medicationSource() {
        return SourceSnapshot.open("medication", Safety.required("LLP_SOURCE_URL"),
                Safety.required("LLP_SOURCE_USERNAME"), Safety.required("LLP_SOURCE_PASSWORD"),
                "llp_fixture");
    }

    private static SourceSnapshot coreSource() {
        return SourceSnapshot.open("core", Safety.required("LLP_CORE_URL"),
                Safety.required("LLP_CORE_USERNAME"), Safety.required("LLP_CORE_PASSWORD"),
                "lab_core");
    }

    private static Path evidenceDirectory() {
        String value = System.getenv("LLP_EVIDENCE_DIR");
        return value == null || value.isBlank() ? null : Path.of(value);
    }

    private static void debug(Throwable failure) {
        if (Boolean.getBoolean("llp.transfer.debug")) {
            failure.printStackTrace(System.err);
        }
    }
}
