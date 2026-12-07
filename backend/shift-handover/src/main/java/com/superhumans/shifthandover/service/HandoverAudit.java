package com.superhumans.shifthandover.service;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.AuditEventFactory;
import com.superhumans.audit.AuditEventWriter;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Mandatory handover audit writer (issue #514).
 *
 * <p>Unlike {@code DomainAuditEmitter}, a failure here propagates to the caller:
 * handover mutations are declared mandatory in the audit policy, so a successful
 * business commit without its canonical event is not allowed. The outbox append
 * joins the existing handover transaction, which means a recording failure rolls
 * the mutation back and a later delivery failure only keeps the committed event
 * queued for the relay.
 *
 * <p>The payload is limited to identifiers and status codes: no patient data, no
 * free-text reason, no request body. The trusted request context (route template,
 * correlation ids, IP) is attached by the shared factory and never comes from the
 * client payload.
 */
public final class HandoverAudit {

    static final String DUTY_CONFIRM = "handover.duty.confirm";

    private final AuditEventFactory factory;
    private final AuditEventWriter writer;
    private final Clock clock;

    public HandoverAudit(AuditEventFactory factory, AuditEventWriter writer, Clock clock) {
        this.factory = factory;
        this.writer = writer;
        this.clock = clock;
    }

    /**
     * Records the personal duty signature. {@code evidenceId} is the immutable
     * {@code handover_duty_events} row created by the same transaction, so the
     * canonical event can always be traced back to the local append-only fact.
     */
    public void dutyConfirmed(HandoverService.Actor actor, UUID departmentId, LocalDate date, String side,
            UUID evidenceId) {
        if (actor == null || departmentId == null || date == null || side == null || evidenceId == null) {
            throw new IllegalArgumentException("Duty confirmation audit requires the complete fact identity");
        }
        writer.append(factory.attachRequestContext(AuditEvent.builder()
                .occurredAt(clock.instant())
                .actor(new AuditEvent.AuditActor(AuditEvent.ActorType.USER,
                        Long.toString(actor.id()), null, null, Set.of(actor.role()), null, null))
                .eventClass(EventClass.BUSINESS)
                .module("handover")
                .functionalArea("duty")
                .action(DUTY_CONFIRM)
                .actionType(ActionType.SIGN)
                .target(new AuditEvent.AuditTarget("HandoverDuty", departmentId.toString(),
                        date + "/" + side))
                .relatedEntities(List.of(new AuditEvent.AuditTarget(
                        "HandoverDutyEvent", evidenceId.toString(), null)))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.WEB_UI)
                .build()));
    }
}