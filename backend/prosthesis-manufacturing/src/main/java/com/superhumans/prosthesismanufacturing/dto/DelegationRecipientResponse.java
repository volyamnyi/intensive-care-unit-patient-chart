package com.superhumans.prosthesismanufacturing.dto;

/** Minimal recipient directory entry: no login, email, phone or grants. */
public record DelegationRecipientResponse(
        Long id,
        String fullName,
        String role) {
}