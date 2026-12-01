package com.superhumans.prosthesismanufacturing.entity;

/** Lifecycle of a delegation request (decisions 5 and 10). */
public enum DelegationRequestStatus {
    PENDING,
    ACCEPTED,
    DECLINED,
    CANCELLED,
    EXPIRED,
    INVALID
}