package com.superhumans.shifthandover.service;

/**
 * Default transport: deliberately unconfigured. The local outbox is an audit trail,
 * not proof that any recipient was notified.
 */
public final class UnconfiguredHandoverNotificationTransport implements HandoverNotificationTransport {
    @Override
    public String name() {
        return "NOT_CONFIGURED";
    }

    @Override
    public boolean configured() {
        return false;
    }

    @Override
    public DeliveryResult send(Message message) {
        return DeliveryResult.failed("TRANSPORT_NOT_CONFIGURED");
    }
}
