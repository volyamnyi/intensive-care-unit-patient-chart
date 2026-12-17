package com.superhumans.equipment;

/** The mail component or sender address is not configured; other features keep working. */
public class MailNotConfiguredException extends RuntimeException {

    public MailNotConfiguredException() {
        super("Mail sender is not configured");
    }
}