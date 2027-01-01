package com.superhumans.medicationsheet.service;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.AuditEventFactory;
import com.superhumans.audit.AuditEventSerializer;
import com.superhumans.medicationsheet.legacy.LegacyImport;
import com.superhumans.medicationsheet.legacy.LegacyImport.Run;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

@Service
public class LegacyImportService {
    private final EntityManagerFactory med;
    private final AuditEventFactory factory;
    private final AuditEventSerializer serializer;

    public LegacyImportService(@Qualifier("medEntityManagerFactory") EntityManagerFactory med,
            AuditEventFactory factory, AuditEventSerializer serializer) {
        this.med = med;
        this.factory = factory;
        this.serializer = serializer;
    }

    public record Report(int sheets, int skipped, Map<String,Integer> rows, String token) {}
    public Report execute(String scope, String token, long actor) {
        return execute(scope,token,actor,ignored -> {});
    }

    public Report execute(String scope, String token, long actor, Consumer<LegacyImport.Progress> progress) {
        return isolated(c -> {
            var plan = LegacyImport.run(c, scope, token, actor, audit(c), progress);
            return new Report(plan.pending().size(), plan.skipped(), plan.rows(),
                    token == null && !plan.pending().isEmpty() ? plan.token() : null);
        });
    }

    LegacyImport.Audit audit(Connection connection) {
        return new LegacyImport.Audit() {
            @Override
            public void previewed(int count) throws SQLException {
                append(AuditEvent.builder().eventClass(EventClass.USER_ACTIVITY)
                        .action("medication.list.view").actionType(ActionType.VIEW)
                        .affectedRecords(count));
            }

            @Override
            public void created(int patient, String id) throws SQLException {
                append(AuditEvent.builder().eventClass(EventClass.BUSINESS)
                        .action("medication.list.create").actionType(ActionType.CREATE)
                        .target(new AuditEvent.AuditTarget("PrescriptionList", id, Integer.toString(patient)))
                        .affectedRecords(1));
            }

            @Override
            public void updated(int patient, String id) throws SQLException {
                append(AuditEvent.builder().eventClass(EventClass.BUSINESS)
                        .action("medication.list.reimport").actionType(ActionType.UPDATE)
                        .target(new AuditEvent.AuditTarget("PrescriptionList", id, Integer.toString(patient)))
                        .affectedRecords(1));
            }

            // This connection is owned by the importer, outside Spring's transaction manager.
            // The event must commit or roll back together with the sheet and import ledger.
            private void append(AuditEvent.AuditEventBuilder builder) throws SQLException {
                var event = factory.attachRequestContext(builder.actor(AuditActorResolver.fromCurrentContext())
                        .module("medication").functionalArea("prescription-list")
                        .source(AuditEvent.AuditSource.ADMIN_TOOL).outcome(AuditEvent.AuditOutcome.SUCCESS).build());
                try (var ps = connection.prepareStatement(
                        "INSERT INTO llp.audit_outbox(audit_id,payload,payload_hash) VALUES (?,?,?)")) {
                    ps.setString(1, event.auditId().toString());
                    ps.setString(2, serializer.serialize(event));
                    ps.setString(3, serializer.sha256(event));
                    if (ps.executeUpdate() != 1) throw new SQLException("Missing import audit event");
                }
            }
        };
    }

    public Set<UUID> importedIds(long patient) {
        return isolated(c -> "Microsoft SQL Server".equals(c.getMetaData().getDatabaseProductName())
                ? LegacyImport.importedIds(c,patient) : Set.of());
    }

    public LegacyImport.ArchivePage archive(Long patientId, int page) {
        return isolated(c -> LegacyImport.archivePage(c, patientId, page));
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
