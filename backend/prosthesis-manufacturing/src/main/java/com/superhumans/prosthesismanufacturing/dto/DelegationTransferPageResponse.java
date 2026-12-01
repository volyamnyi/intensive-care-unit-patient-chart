package com.superhumans.prosthesismanufacturing.dto;

import java.util.List;

/** Paged scoped history of delegation transitions for one instance. */
public record DelegationTransferPageResponse(
        List<DelegationTransferResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        Long originalUserId,
        Long currentUserId) {
}