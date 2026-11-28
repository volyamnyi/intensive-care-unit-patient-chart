package com.superhumans.shifthandover.service;

/**
 * Optional outbound notification transport. A handover module without a configured
 * transport keeps every notification in PENDING and never claims delivery.
 */
public interface HandoverNotificationTransport {
    /** Stable, non-secret transport identifier exposed to operators. */
    String name();

    /** False means no delivery attempt is possible or truthful. */
    boolean configured();

    DeliveryResult send(Message message);

    record Message(java.util.UUID eventId, java.util.UUID handoverId, String action, String reason) {}

    record DeliveryResult(boolean delivered, String errorCode) {
        public static DeliveryResult deliveredNow() {
            return new DeliveryResult(true, null);
        }

        public static DeliveryResult failed(String errorCode) {
            return new DeliveryResult(false, errorCode);
        }
    }
}
