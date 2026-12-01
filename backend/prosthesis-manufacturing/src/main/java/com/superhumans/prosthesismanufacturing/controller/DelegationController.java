package com.superhumans.prosthesismanufacturing.controller;

import com.superhumans.prosthesismanufacturing.dto.DelegationDeclineRequest;
import com.superhumans.prosthesismanufacturing.dto.DelegationOfferRequest;
import com.superhumans.prosthesismanufacturing.dto.DelegationPageResponse;
import com.superhumans.prosthesismanufacturing.dto.DelegationRecipientResponse;
import com.superhumans.prosthesismanufacturing.dto.DelegationResponse;
import com.superhumans.prosthesismanufacturing.dto.EligibleInstanceResponse;
import com.superhumans.prosthesismanufacturing.dto.PageResponse;
import com.superhumans.prosthesismanufacturing.service.DelegationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Delegation proposals: create, accept, decline, cancel and read lists. */
@RestController
@RequestMapping("/api/prosthesis-manufacturing/delegations")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Tag(name = "Flow delegations", description = "Transfer of responsibility for prosthetics processes")
public class DelegationController {

    static final String MODULE_ACCESS =
            "@permissionService.hasAny('PROSTHETICS_DASHBOARD','MODULE_PROSTHETICS_ACCESS')";
    static final String SEND_ACCESS =
            "@permissionService.hasAny('PROSTHETICS_INSTANCE_DELEGATE',"
                    + "'PROSTHETICS_INSTANCE_FORCE_DELEGATE')";

    DelegationService delegationService;
    CurrentUser currentUser;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(SEND_ACCESS + " and " + MODULE_ACCESS)
    @Operation(summary = "Create a pending delegation request (own or forced)")
    public DelegationResponse offer(@Valid @RequestBody DelegationOfferRequest request) {
        return delegationService.offer(request, currentUser.userId());
    }

    @PostMapping("/{id}/accept")
    @PreAuthorize(MODULE_ACCESS)
    @Operation(summary = "Accept a pending delegation request")
    public DelegationResponse accept(@PathVariable UUID id) {
        return delegationService.accept(id, currentUser.userId());
    }

    @PostMapping("/{id}/decline")
    @PreAuthorize("@permissionService.has('PROSTHETICS_INSTANCE_RECEIVE') and " + MODULE_ACCESS)
    @Operation(summary = "Decline a pending delegation request")
    public DelegationResponse decline(@PathVariable UUID id,
            @Valid @RequestBody(required = false) DelegationDeclineRequest request) {
        return delegationService.decline(id, currentUser.userId(),
                request == null ? null : request.reason());
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize(SEND_ACCESS + " and " + MODULE_ACCESS)
    @Operation(summary = "Cancel a pending delegation request")
    public DelegationResponse cancel(@PathVariable UUID id) {
        return delegationService.cancel(id, currentUser.userId());
    }

    @GetMapping("/incoming")
    @PreAuthorize("@permissionService.has('PROSTHETICS_INSTANCE_RECEIVE') and " + MODULE_ACCESS)
    @Operation(summary = "Delegation requests addressed to the current user")
    public DelegationPageResponse incoming(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return delegationService.incoming(currentUser.userId(), status, page, size);
    }

    @GetMapping("/outgoing")
    @PreAuthorize(SEND_ACCESS + " and " + MODULE_ACCESS)
    @Operation(summary = "Delegation requests created by the current user")
    public DelegationPageResponse outgoing(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return delegationService.outgoing(currentUser.userId(), status, page, size);
    }

    @GetMapping("/eligible-instances")
    @PreAuthorize(SEND_ACCESS + " and " + MODULE_ACCESS)
    @Operation(summary = "Transferable instances: own by default, all for forced transfer")
    public PageResponse<EligibleInstanceResponse> eligibleInstances(
            @RequestParam(defaultValue = "own") String scope,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return delegationService.eligible(currentUser.userId(), scope, page, size);
    }

    @GetMapping("/recipients")
    @PreAuthorize(SEND_ACCESS + " and " + MODULE_ACCESS)
    @Operation(summary = "Active recipients with RECEIVE and STEP_COMPLETE")
    public PageResponse<DelegationRecipientResponse> recipients(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) List<UUID> instanceIds,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return delegationService.recipients(
                currentUser.userId(), query, instanceIds, page, size);
    }
}