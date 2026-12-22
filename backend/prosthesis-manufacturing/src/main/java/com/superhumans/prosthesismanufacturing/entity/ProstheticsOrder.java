package com.superhumans.prosthesismanufacturing.entity;

import com.superhumans.entity.base.BaseEntity;

import jakarta.persistence.*;
import lombok.*;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.LocalDate;

@Entity
@Table(name = "prosthetics_orders")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ProstheticsOrder extends BaseEntity {

    @Column(name = "order_number", nullable = false, length = 32)
    String orderNumber;

    @Column(name = "mis_order_number")
    String misOrderNumber;

    public String displayOrderNumber() {
        if (misOrderNumber != null && !misOrderNumber.isBlank()) {
            return misOrderNumber;
        }
        return orderNumber != null && orderNumber.startsWith("MIS-") ? null : orderNumber;
    }

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_id", nullable = false)
    ProstheticsPatient patient;

    @Column(name = "prosthesis_type", length = 64)
    String prosthesisType;

    @Enumerated(EnumType.STRING)
    @Column(name = "product_type", length = 32)
    ProductType productType;

    @Column(name = "amputation_level", length = 64)
    String amputationLevel;

    @Enumerated(EnumType.STRING)
    @Column(name = "limb_side", length = 16)
    LimbSide limbSide;

    @Column(name = "doctor_name")
    String doctorName;

    @Column(name = "prescription_date")
    LocalDate prescriptionDate;

    @Column(name = "materials", columnDefinition = "jsonb")
    @JdbcTypeCode(SqlTypes.JSON)
    String materials;

    @Column(name = "product_code", length = 128)
    String productCode;

    @Column(name = "manufacturing_approach")
    String manufacturingApproach;

    @Column(name = "approval_number", length = 32)
    String approvalNumber;

    @Column(name = "approval_registry", length = 64)
    String approvalRegistry;

    @Column(name = "approval_seq", length = 16)
    String approvalSeq;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    @Builder.Default
    OrderStatus status = OrderStatus.NEW;
}
