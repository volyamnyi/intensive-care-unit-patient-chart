package com.superhumans.equipment;

import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.AuditEventFactory;
import com.superhumans.audit.AuditEventWriter;
import java.util.function.Function;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs an equipment command and its canonical {@code platform.equipment.*}
 * audit fact in one core transaction.
 *
 * <p>Unlike {@code AuditEventRecorder}/{@code DomainAuditEmitter}, which are
 * fail-safe by policy, this executor uses the transactional core writer
 * directly: an audit write failure rolls the business change back, and a
 * business failure leaves no event. Controllers must not start their own
 * transaction manager; they call this executor (or a service wrapping it).
 *
 * <p>Repeated commands are the caller's responsibility: if the command is
 * idempotent and detects an already accepted request, the event factory must
 * return {@code null} so no duplicate fact is written.
 */
@Slf4j
@Service
public class EquipmentCommandExecutor {

    private final TransactionTemplate transaction;
    private final AuditEventWriter platformAuditEventWriter;
    private final AuditEventFactory auditEventFactory;

    public EquipmentCommandExecutor(
            @Qualifier("coreTransactionManager") PlatformTransactionManager coreTransactionManager,
            @Qualifier("platformAuditEventWriter") AuditEventWriter platformAuditEventWriter,
            AuditEventFactory auditEventFactory) {
        this.transaction = new TransactionTemplate(coreTransactionManager);
        this.platformAuditEventWriter = platformAuditEventWriter;
        this.auditEventFactory = auditEventFactory;
    }

    /**
     * Executes the command, then appends the event inside the same core
     * transaction. A null event means the command was a no-op/replay.
     */
    public <T> T execute(Supplier<T> command, Function<T, AuditEvent> eventFactory) {
        return transaction.execute(status -> {
            T result = command.get();
            AuditEvent event = eventFactory == null ? null : eventFactory.apply(result);
            if (event != null) {
                platformAuditEventWriter.append(auditEventFactory.attachRequestContext(event));
            }
            return result;
        });
    }

    /** Convenience for a command that does not emit an audit fact. */
    public <T> T execute(Supplier<T> command) {
        return execute(command, null);
    }
}