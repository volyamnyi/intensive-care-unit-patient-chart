package com.superhumans.prosthesismanufacturing.dto;

import jakarta.validation.constraints.Size;

/** Optional recipient note when declining a delegation request. */
public record DelegationDeclineRequest(
        @Size(max = 500) String reason) {
}