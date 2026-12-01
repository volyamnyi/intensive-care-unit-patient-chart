package com.superhumans.prosthesismanufacturing.dto;

import java.util.List;

/** Generic page envelope for recipient and eligible-instance choices. */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages) {
}