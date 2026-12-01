package com.superhumans.prosthesismanufacturing.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * Create a delegation proposal. The server resolves the current owner and
 * never accepts actor/from/status/grant fields from the client.
 */
public record DelegationOfferRequest(
        @NotNull UUID requestKey,
        @NotNull Long recipientUserId,
        @NotEmpty @Size(min = 1, max = 20) List<@Valid DelegationItemRequest> items,
        @Size(max = 500) String reason,
        Boolean force) {
}