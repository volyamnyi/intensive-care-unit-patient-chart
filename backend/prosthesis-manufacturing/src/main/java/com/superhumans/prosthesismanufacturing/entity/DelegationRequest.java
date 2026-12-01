package com.superhumans.prosthesismanufacturing.entity;

import com.superhumans.entity.base.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

/**
 * A delegation proposal (decision 2026-12-01). The request never changes the
 * current assignee until it is accepted; it exists to carry recipient consent,
 * idempotency and the operational state of a pending transfer.
 */
@Entity
@Table(name = "prosthetics_delegation_requests")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class DelegationRequest extends BaseEntity {

    @Column(name = "initiator_user_id", nullable = false)
    Long initiatorUserId;

    @Column(name = "recipient_user_id", nullable = false)
    Long recipientUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    DelegationRequestStatus status;

    @Column(name = "force", nullable = false)
    boolean force;

    @Column(name = "reason_text", length = 500)
    String reasonText;

    @Column(name = "request_key", nullable = false, updatable = false)
    UUID requestKey;

    @Column(name = "fingerprint", nullable = false, length = 64)
    String fingerprint;

    @Column(name = "expires_at", nullable = false)
    Instant expiresAt;

    @Column(name = "decided_at")
    Instant decidedAt;
}