package com.superhumans.prosthesismanufacturing.dto;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

/** Minimal delegation projection for incoming/outgoing lists and receipts. */
public record DelegationResponse(
        UUID requestId,
        String status,
        boolean force,
        Long initiatorUserId,
        String initiatorName,
        Long recipientUserId,
        String recipientName,
        int itemCount,
        String reason,
        LocalDateTime createdAt,
        Instant expiresAt,
        Instant decidedAt) {
}