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
    HandoverNextShiftController.class, HandoverNotificationController.class})
public class HandoverExceptionHandler {
    public record Failure(String code, String message, String correlationId) {}

    @ExceptionHandler(HandoverFailure.class)
    public ResponseEntity<Failure> failure(HandoverFailure failure) {
        return ResponseEntity.status(failure.status()).body(new Failure(
                failure.code(), failure.getMessage(), UUID.randomUUID().toString()));
    }
}
