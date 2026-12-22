package com.superhumans.medicationsheet.entity;

import com.superhumans.entity.base.BaseEntity;

import jakarta.persistence.*;
import lombok.*;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.hibernate.annotations.BatchSize;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "prescription_items")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PrescriptionItem extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "list_id", nullable = false)
    PrescriptionList list;

    @Column(name = "medicine_name", nullable = false, length = 500)
    String medicineName;

    @Column(name = "medicine_atc_code", length = 20)
    String medicineAtcCode;

    /**
     * MIS medicine category ({@code medicineCategoryID} from
     * {@code spiMedicineItemKindDetails}) captured from the live MIS catalog
     * when the item is created. It is the ONLY criterion for the second-nurse
     * confirmation: category 7 (high risk) requires it, every other valid
     * category does not. {@code null} means "category unknown" - legacy rows
     * and names MIS does not know - and the execution rule then fails closed
     * (2P stays mandatory).
     */
    @Column(name = "medicine_category_id")
    Long medicineCategoryId;

    @Column(name = "medicine_category_name", length = 255)
    String medicineCategoryName;

    /**
     * MIS medicine package name ({@code medicinePackageName} from
     * {@code spiMedicineItemKindDetails}) captured from the live MIS catalog
     * when the item is created. The whole row blinks only for blood components
     * ("Компоненти та препарати крові"). {@code null} means "package unknown" -
     * legacy rows and names MIS does not know - and the row does not blink; the
     * rule is NOT fail-closed (only the second-nurse rule is).
     */
    @Column(name = "medicine_package_name", length = 255)
    String medicinePackageName;

    @Column(name = "medicine_method", length = 255)
    String medicineMethod;

    @Column(length = 255)
    String regime;

    @Column(length = 32)
    String status;

    @Column(name = "sort_order")
    Integer sortOrder;

    @OneToMany(mappedBy = "item", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 50)
    @OrderBy("dayDate ASC")
    @Builder.Default
    List<PrescriptionItemDay> days = new ArrayList<>();
}
