package com.superhumans.audit;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * Single collaborator used by domain services to emit canonical audit events.
 * Attaches request correlation and the current operation root, then appends to
 * the module-local durable outbox (feature modules) or the core store
 * (platform module) — always inside the caller's business transaction.
 * Stores requiring atomic append propagate failures to the enclosing business
 * transaction. Other modules retain their existing best-effort policy.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DomainAuditEmitter {

    private final AuditEventFactory eventFactory;
    @Qualifier("platformAuditEventWriter")
    private final AuditEventWriter platformAuditEventWriter;
    private final List<AuditOutboxStore> outboxStores;
    private final AuditMetrics auditMetrics;

    private Map<String, AuditOutboxStore> storesByModule() {
        return outboxStores.stream()
                .collect(Collectors.toUnmodifiableMap(AuditOutboxStore::module, Function.identity()));
    }

    public void emit(String expectedModule, java.util.function.Supplier<AuditEvent> eventSupplier) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager
                .isCurrentTransactionReadOnly()) {
            // An outbox INSERT inside a read-only transaction aborts the whole
            // PostgreSQL transaction — even swallowed, it would poison the
            // caller. Read events belong to read-write boundaries
            // (controllers); internal fetches inside read-only work skip.
            log.warn("Domain audit emission skipped in read-only transaction module={}", expectedModule);
            auditMetrics.skippedReadOnly(expectedModule);
            return;
        }
        AuditEvent event = null;
        try {
            event = eventSupplier.get();
            AuditEvent enriched = eventFactory.attachRequestContext(event);
            UUID rootId = AuditOperationContext.currentRootId();
            if (rootId != null && enriched.parentAuditId() == null
                    && !rootId.equals(enriched.auditId())) {
                enriched = enriched.toBuilder().parentAuditId(rootId).build();
            }
            if (!expectedModule.equals(enriched.module())) {
                log.warn("Audit module routing follows the event, not the call site: "
                        + "expected={} actual={} action={}",
                        expectedModule, enriched.module(), enriched.action());
            }
            writerFor(enriched.module()).append(enriched);
            auditMetrics.emitted(enriched.module());
        } catch (RuntimeException exception) {
            log.warn("Domain audit emission failed module={} action={} errorType={}",
                    expectedModule, event == null ? null : event.action(),
                    exception.getClass().getSimpleName());
            auditMetrics.failed(expectedModule, exception.getClass().getSimpleName());
            if (outboxStores.stream().anyMatch(store -> expectedModule.equals(store.module())
                    && store.requiresAtomicAppend())) {
                throw new IllegalStateException("Required local audit append failed", exception);
            }
        }
    }

    public AuditOperationContext.Scope beginOperation(UUID rootAuditId) {
        return AuditOperationContext.begin(rootAuditId);
    }

    private AuditEventWriter writerFor(String module) {
        if ("platform".equals(module)) {
            return platformAuditEventWriter;
        }
        AuditOutboxStore store = storesByModule().get(module);
        if (store == null) {
            throw new IllegalArgumentException("Unknown audit module: " + module);
        }
        return store;
    }
}
