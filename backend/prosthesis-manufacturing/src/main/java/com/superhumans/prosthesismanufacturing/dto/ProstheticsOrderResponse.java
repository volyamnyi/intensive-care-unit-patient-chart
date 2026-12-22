package com.superhumans.prosthesismanufacturing.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ProstheticsOrderResponse {
    UUID id;
    String orderNumber;
    String misOrderNumber;
    String patientId;
    String prosthesisType;
    String productType;
    String amputationLevel;
    String limbSide;
    String doctorName;
    LocalDate prescriptionDate;
    String materials;
    String productCode;
    String manufacturingApproach;
    String approvalNumber;
    String approvalRegistry;
    String approvalSeq;
    String status;
    LocalDateTime createdAt;
    LocalDateTime updatedAt;
}
