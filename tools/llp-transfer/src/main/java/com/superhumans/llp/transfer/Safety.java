package com.superhumans.llp.transfer;

import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

/** Lab-only connection policy. Corporate use needs a separately approved policy. */
final class Safety {
    static final String LAB_TARGET_URL =
            "jdbc:sqlserver://127.0.0.1:11433;databaseName=LLPLab;encrypt=true;trustServerCertificate=true";
    static final String LAB_TARGET_USER = "llp_test";
    static final Set<String> LAB_SOURCE_DATABASES = Set.of("llp_fixture", "lab_core");

    private Safety() {
    }

    static String required(String key) {
        return required(System::getenv, key);
    }

    static String required(Function<String, String> environment, String key) {
        String value = environment.apply(key);
        if (value == null || value.isBlank()) {
            throw new TransferException("MISSING_ENV_" + key);
        }
        return value;
    }

    static void validateTarget(String url, String user, String password) {
        if (!LAB_TARGET_URL.equals(url) || !LAB_TARGET_USER.equals(user)
                || password == null || password.isBlank()) {
            throw new TransferException("INVALID_LAB_TARGET");
        }
        if (url.toLowerCase(Locale.ROOT).contains("password=")
                || url.toLowerCase(Locale.ROOT).contains("user=")) {
            throw new TransferException("INLINE_CREDENTIALS_FORBIDDEN");
        }
    }

    static void validateSource(String role, String url, String user, String password) {
        if (url == null || !url.startsWith("jdbc:postgresql://127.0.0.1:15433/")
                || url.indexOf('?') >= 0 || url.indexOf(';') >= 0
                || user == null || user.isBlank() || password == null || password.isBlank()) {
            throw new TransferException("INVALID_LAB_SOURCE_" + role);
        }
        String database = url.substring(url.lastIndexOf('/') + 1);
        if (!LAB_SOURCE_DATABASES.contains(database)) {
            throw new TransferException("UNEXPECTED_LAB_SOURCE_DATABASE_" + role);
        }
    }

    static String database(String url) {
        return url.substring(url.lastIndexOf('/') + 1);
    }
}
