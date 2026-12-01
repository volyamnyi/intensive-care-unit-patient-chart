package com.superhumans.prosthesismanufacturing.dto;

import java.util.List;

/** Stable page envelope used by the delegation read endpoints. */
public record DelegationPageResponse(
        List<DelegationResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages) {
}