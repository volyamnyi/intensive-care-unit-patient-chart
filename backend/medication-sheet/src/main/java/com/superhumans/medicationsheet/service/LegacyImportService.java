package com.superhumans.medicationsheet.service;

import com.superhumans.medicationsheet.legacy.LegacyImport;
import com.superhumans.medicationsheet.legacy.LegacyImport.Run;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.util.List;
import java.util.Map;

@Service
public class LegacyImportService {
    private final EntityManagerFactory med;

    public LegacyImportService(@Qualifier("medEntityManagerFactory") EntityManagerFactory med) {
        this.med = med;
    }

    public record Report(int sheets, int skipped, Map<String,Integer> rows, String token) {}
    public Report execute(String scope, String token, long actor) {
        return isolated(c -> {
            var plan = LegacyImport.run(c, scope, token, actor);
            return new Report(plan.pending().size(), plan.skipped(), plan.rows(),
                    token == null && !plan.pending().isEmpty() ? plan.token() : null);
        });
    }

    public List<Run> history() {
        return isolated(LegacyImport::history);
    }

    // The importer owns its SERIALIZABLE transaction. Never take over a request's JPA connection.
    private <T> T isolated(Work<T> work) {
        try (var session = med.unwrap(SessionFactory.class).openStatelessSession()) {
            return session.doReturningWork(connection -> {
                try {
                    return work.run(connection);
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new IllegalStateException("Legacy import unavailable", e);
                }
            });
        }
    }

    @FunctionalInterface
    private interface Work<T> {
        T run(Connection connection) throws Exception;
    }
}
