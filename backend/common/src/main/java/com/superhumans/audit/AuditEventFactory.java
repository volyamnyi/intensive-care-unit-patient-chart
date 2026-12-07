package com.superhumans.audit;

import org.springframework.stereotype.Component;

/** Attaches trusted backend request context to an already domain-classified event. */
@Component
public class AuditEventFactory {

    /**
     * A Spring path pattern may embed a regex for one variable
     * ({@code /api/handovers/{id}/{operation:ready|submit}}). The audit contract
     * only accepts a sanitized route template, so the variable regex is dropped;
     * a template that still cannot be represented is omitted instead of failing
     * the whole event.
     */
    static String sanitizeRouteTemplate(String routeTemplate) {
        if (routeTemplate == null) {
            return null;
        }
        String sanitized = routeTemplate.replaceAll("\\{([A-Za-z0-9_.-]+):[^}]*}", "{$1}");
        return sanitized.matches("^/(?:[A-Za-z0-9._{}-]+/?)*$") ? sanitized : null;
    }

    public AuditEvent attachRequestContext(AuditEvent event) {
        AuditRequestContext.Context context = AuditRequestContext.current();
        if (context == null) {
            return event;
        }
        AuditEvent.AuditHttpContext httpContext = event.httpContext() == null
                ? new AuditEvent.AuditHttpContext(context.httpMethod(),
                        sanitizeRouteTemplate(context.routeTemplate()))
                : event.httpContext();
        Long durationMs = event.durationMs() == null
                ? Math.max(0L, (System.nanoTime() - context.startedAtNanos()) / 1_000_000L)
                : event.durationMs();
        String ipAddress = event.ipAddress() == null ? context.clientIp() : event.ipAddress();
        return event.toBuilder()
                .requestId(event.requestId() == null ? context.requestId() : event.requestId())
                .userActionId(event.userActionId() == null ? context.userActionId() : event.userActionId())
                .correlationId(event.correlationId() == null ? context.correlationId() : event.correlationId())
                .httpContext(httpContext)
                .ipAddress(ipAddress)
                .durationMs(durationMs)
                .build();
    }
}
