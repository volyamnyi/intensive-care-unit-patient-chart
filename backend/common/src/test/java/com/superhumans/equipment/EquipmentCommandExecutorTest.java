package com.superhumans.equipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.superhumans.audit.AuditActionDefinition;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.AuditEventFactory;
import com.superhumans.audit.AuditEventWriter;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

class EquipmentCommandExecutorTest {

    private PlatformTransactionManager transactionManager;
    private TransactionStatus transactionStatus;
    private AuditEventWriter writer;
    private AuditEventFactory eventFactory;
    private EquipmentCommandExecutor executor;

    @BeforeEach
    void setUp() {
        transactionManager = mock(PlatformTransactionManager.class);
        transactionStatus = mock(TransactionStatus.class);
        writer = mock(AuditEventWriter.class);
        eventFactory = mock(AuditEventFactory.class);
        when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
        when(eventFactory.attachRequestContext(any())).thenAnswer(invocation -> invocation.getArgument(0));
        executor = new EquipmentCommandExecutor(transactionManager, writer, eventFactory);
    }

    @Test
    void commitsTheCommandAndAppendsTheEventInTheSameTransaction() {
        AtomicBoolean committed = new AtomicBoolean(false);
        AuditEvent event = event();

        String result = executor.execute(
                () -> {
                    committed.set(true);
                    return "ok";
                },
                ignored -> event);

        assertThat(result).isEqualTo("ok");
        assertThat(committed).isTrue();
        verify(writer).append(event);
        verify(transactionManager).commit(transactionStatus);
    }

    @Test
    void aWriterFailureRollsTheBusinessChangeBack() {
        AuditEvent event = event();
        org.mockito.Mockito.doThrow(new IllegalStateException("audit unavailable"))
                .when(writer).append(event);

        assertThatThrownBy(() -> executor.execute(() -> "ok", ignored -> event))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("audit unavailable");

        verify(transactionManager).rollback(transactionStatus);
        verify(transactionManager, never()).commit(transactionStatus);
    }

    @Test
    void aNullEventMeansReplayAndDoesNotAppend() {
        String result = executor.execute(() -> "replayed", ignored -> null);

        assertThat(result).isEqualTo("replayed");
        verify(writer, never()).append(any());
        verify(transactionManager).commit(transactionStatus);
    }

    private static AuditEvent event() {
        return AuditEvent.builder()
                .auditId(UUID.randomUUID())
                .schemaVersion(AuditEvent.CURRENT_SCHEMA_VERSION)
                .occurredAt(Instant.now())
                .actor(new AuditEvent.AuditActor(
                        AuditEvent.ActorType.USER, "42", "admin", null,
                        Set.of("ADMINISTRATOR"), null, null))
                .eventClass(AuditActionDefinition.EventClass.SECURITY)
                .module("platform")
                .functionalArea("rbac")
                .action("platform.rbac.permission.grant")
                .actionType(AuditActionDefinition.ActionType.PERMISSION_GRANT)
                .target(new AuditEvent.AuditTarget("RolePermission", "DOCTOR:TEST", null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.API)
                .build();
    }
}