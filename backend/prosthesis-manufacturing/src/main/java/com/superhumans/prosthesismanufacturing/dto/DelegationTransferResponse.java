package com.superhumans.prosthesismanufacturing.dto;

import java.time.Instant;
import java.util.UUID;

/** One canonical audit transition shown in the scoped instance history. */
public record DelegationTransferResponse(
        UUID auditId,
        String action,
        Long actorUserId,
        String actorName,
        Instant occurredAt,
        Long fromUserId,
        Long toUserId,
        UUID delegationRequestId) {
}