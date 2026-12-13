package com.superhumans.equipment;

/** The SMTP server rejected or failed the one manual test send. */
public class MailDeliveryException extends RuntimeException {

    public MailDeliveryException(Throwable cause) {
        super("Mail delivery failed", cause);
    }
}