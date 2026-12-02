package com.superhumans.shifthandover.controller;

import com.superhumans.shifthandover.service.HandoverFailure;
import java.util.UUID;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(-1)
@RestControllerAdvice(assignableTypes = {HandoverController.class, HandoverAuthorityController.class,
    HandoverClinicalController.class, HandoverAmendmentController.class, HandoverRecipientController.class,
    HandoverQueryController.class, HandoverReportController.class, HandoverSourceEventController.class, HandoverTaskController.class,
    HandoverNextShiftController.class, HandoverNotificationController.class, HandoverSourceChangeController.class,
    HandoverMaterialityController.class, HandoverStatisticsController.class,
    HandoverDepartmentController.class, HandoverDirectoryController.class, HandoverDutyController.class,
    HandoverPatientPprController.class, HandoverListPprController.class, HandoverPprReadController.class})
public class HandoverExceptionHandler {
    public record Failure(String code, String message, String correlationId) {}

    @ExceptionHandler(HandoverFailure.class)
    public ResponseEntity<Failure> failure(HandoverFailure failure) {
        return ResponseEntity.status(failure.status()).body(new Failure(
                failure.code(), failure.getMessage(), UUID.randomUUID().toString()));
    }

    /** Concurrent create/replay race: the unique constraint is the backstop, not a 500. */
    @ExceptionHandler(org.springframework.dao.DuplicateKeyException.class)
    public ResponseEntity<Failure> duplicate() {
        return ResponseEntity.status(409).body(new Failure("VERSION_CONFLICT",
                "Паралельна операція вже створила цей запис.", UUID.randomUUID().toString()));
    }
}
