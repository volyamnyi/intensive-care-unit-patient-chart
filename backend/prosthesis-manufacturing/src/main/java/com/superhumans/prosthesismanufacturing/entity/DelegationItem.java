package com.superhumans.prosthesismanufacturing.entity;

import com.superhumans.entity.base.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

/**
 * One instance inside a delegation request. {@code pending} is the
 * transaction-safe enforcement of "one open proposal per instance": the
 * database has a partial unique index on {@code instance_id} where
 * {@code is_pending = TRUE}.
 */
@Entity
@Table(name = "prosthetics_delegation_items")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class DelegationItem extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "request_id", nullable = false)
    DelegationRequest request;

    @Column(name = "instance_id", nullable = false, updatable = false)
    UUID instanceId;

    @Column(name = "from_user_id", nullable = false)
    Long fromUserId;

    @Column(name = "version_at_proposal", nullable = false)
    Integer versionAtProposal;

    @Column(name = "version_at_decision")
    Integer versionAtDecision;

    @Column(name = "is_pending", nullable = false)
    boolean pending;
}