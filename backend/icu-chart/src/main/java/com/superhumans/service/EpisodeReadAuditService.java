package com.superhumans.service;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.DomainAuditEmitter;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Only the outbox write needs a transaction. Keep remote MIS reads outside it. */
@Service
@RequiredArgsConstructor
public class EpisodeReadAuditService {
    private final DomainAuditEmitter auditEmitter;

    @Transactional("icuTransactionManager")
    public void recordView(UUID id, Long patientId) {
        auditEmitter.emit("icu", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.USER_ACTIVITY)
                .module("icu")
                .functionalArea("episode")
                .action("icu.episode.record.view")
                .actionType(ActionType.VIEW)
                .target(new AuditEvent.AuditTarget("Episode", id.toString(),
                        patientId == null ? null : patientId.toString()))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.API)
                .build());
    }

    @Transactional("icuTransactionManager")
    public void rosterView(int rosterSize) {
        auditEmitter.emit("icu", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.USER_ACTIVITY)
                .module("icu")
                .functionalArea("roster")
                .action("icu.roster.view")
                .actionType(ActionType.VIEW)
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .affectedRecords(rosterSize)
                .source(AuditEvent.AuditSource.API)
                .build());
    }
}
