package com.superhumans.medicationsheet.repository;


import com.superhumans.medicationsheet.entity.PrescriptionList;
import com.superhumans.medicationsheet.dto.AntibioticReport;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.UUID;

@Repository
public interface PrescriptionListRepository extends JpaRepository<PrescriptionList, UUID> {
    @Query("""
            select new com.superhumans.medicationsheet.dto.AntibioticReport$Plan(
                l.id, l.status, i.id, i.deleted, i.medicineName, i.medicineMethod, i.regime,
                i.medicineCategoryId, i.medicineCategoryName, d.dayDate, p.id, p.period, p.dose,
                p.isPlannedFinished, p.isCompleted, p.isCompletedFinished)
            from PrescriptionDayPart p join p.day d join d.item i join i.list l
            where l.patientId = :patientId and l.deleted = false
              and ((:hospitalizationId is null and l.id = :listId and l.hospitalizationId is null)
                or l.hospitalizationId = :hospitalizationId)
              and coalesce(d.deleted, false) = false and coalesce(p.deleted, false) = false
              and (p.isPlanned = true or p.isCompleted = true or p.isCompletedFinished = true)
              and (coalesce(i.deleted, false) = false or p.isCompleted = true or p.isCompletedFinished = true)
            order by i.id, d.dayDate, p.period, p.id
            """)
    List<AntibioticReport.Plan> reportPlans(Long patientId, UUID hospitalizationId, UUID listId);

    // Bind the UUID as text so SQL Server uses the uniqueidentifier index on the ledger.
    @Query(value = """
            SELECT COUNT_BIG(*) FROM llp_import.legacy_sheet
            WHERE patient_id=:patientId AND target_id=CONVERT(uniqueidentifier,:target)
            """, nativeQuery = true)
    long importRevisions(Long patientId, String target);

    // Newest-first with id tiebreaker (#411 items 4-5).
    List<PrescriptionList> findByPatientIdAndDeletedFalseOrderByCreatedAtDescIdDesc(Long patientId);

    List<PrescriptionList> findByDepartmentIdAndDeletedFalseAndStatusNotOrderByCreatedAtDescIdDesc(
            Long departmentId, String status);
}
