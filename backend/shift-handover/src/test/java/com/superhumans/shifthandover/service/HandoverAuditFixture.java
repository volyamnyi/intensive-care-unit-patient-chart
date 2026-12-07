package com.superhumans.shifthandover.service;

import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.AuditEventFactory;
import java.time.Clock;
import java.util.List;

/**
 * Test construction helper for the mandatory handover audit writer. Production
 * services always receive the real outbox-backed writer; tests that are not about
 * audit use the silent writer, audit tests use the recording one.
 */
public final class HandoverAuditFixture {

    private HandoverAuditFixture() {
    }

    public static HandoverAudit silent() {
        return new HandoverAudit(new AuditEventFactory(), event -> { }, Clock.systemUTC());
    }

    public static HandoverAudit recording(List<AuditEvent> sink) {
        return new HandoverAudit(new AuditEventFactory(), sink::add, Clock.systemUTC());
    }
}