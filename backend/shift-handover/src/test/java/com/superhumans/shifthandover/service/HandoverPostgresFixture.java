package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Use a pre-created database per class with it_handover_<run>_{suite}, or a single URL for one class. */
final class HandoverPostgresFixture {
    private HandoverPostgresFixture() {
    }

    static DriverManagerDataSource open(Class<?> suite) {
        String url = System.getProperty("handover.postgres.url", "")
                .replace("{suite}", suite.getSimpleName().toLowerCase(Locale.ROOT));
        assertTrue(url.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/it_handover_[a-zA-Z0-9_]+"),
                "A dedicated local it_handover_* database is required");
        return new DriverManagerDataSource(url,
                System.getenv().getOrDefault("HANDOVER_TEST_USER", "postgres"),
                System.getenv().getOrDefault("HANDOVER_TEST_PASSWORD", ""));
    }
}
