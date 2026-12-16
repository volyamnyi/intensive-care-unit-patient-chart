package com.superhumans.llp.transfer;

/** Fault injection for the isolated rehearsal. Inactive unless explicitly enabled. */
final class TestHook {
    private final boolean enabled;
    private int beforeCommit;
    private int afterCommit;

    private TestHook(boolean enabled, int beforeCommit, int afterCommit) {
        this.enabled = enabled;
        this.beforeCommit = beforeCommit;
        this.afterCommit = afterCommit;
    }

    static TestHook fromEnvironment() {
        boolean enabled = Boolean.getBoolean("llp.transfer.test");
        return new TestHook(enabled,
                integer("LLP_TEST_FAIL_BEFORE_COMMIT"),
                integer("LLP_TEST_FAIL_AFTER_COMMITS"));
    }

    private static int integer(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) {
            return -1;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException invalid) {
            throw new TransferException("INVALID_TEST_HOOK");
        }
    }

    void beforeCommit() {
        if (enabled && beforeCommit >= 0 && beforeCommit-- == 0) {
            throw new TransferException("TEST_FAILURE_BEFORE_COMMIT");
        }
    }

    void afterCommit() {
        if (enabled && afterCommit >= 0 && afterCommit-- == 0) {
            throw new TransferException("TEST_FAILURE_AFTER_COMMIT");
        }
    }
}
