package com.superhumans.medicationsheet.dto;

import lombok.*;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import java.util.List;
import java.util.UUID;

@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PrescriptionItemResponse {
    UUID id;
    UUID listId;
    String medicineName;
    String medicineAtcCode;
    /**
     * MIS medicine category captured at add time ({@code medicineCategoryID}).
     * Null = category unknown -> the server keeps requiring the second-nurse
     * confirmation (fail closed). The client only mirrors the rule for the UI;
     * the server stays the authority.
     */
    Long medicineCategoryId;
    String medicineMethod;
    String regime;
    String status;
    Integer sortOrder;
    List<PrescriptionDayPartNested> dayParts;
}
