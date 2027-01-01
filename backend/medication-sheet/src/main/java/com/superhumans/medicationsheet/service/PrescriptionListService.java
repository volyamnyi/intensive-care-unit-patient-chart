package com.superhumans.medicationsheet.service;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.DataClass;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditChanges;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.medicationsheet.entity.PrescriptionList;
import com.superhumans.medicationsheet.dto.AntibioticReport;
import com.superhumans.exception.BusinessException;
import com.superhumans.exception.DocumentLockedException;
import com.superhumans.exception.ErrorCode;
import com.superhumans.exception.NotFoundException;
import com.superhumans.medicationsheet.repository.PrescriptionListRepository;
import com.superhumans.mis.MisService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class PrescriptionListService {

    PrescriptionListRepository listRepository;
    DomainAuditEmitter auditEmitter;
    MisService misService;
    PatientListLock patientListLock;

    @Transactional(transactionManager = "medCommandTransactionManager", readOnly = true)
    public List<AntibioticReport.Plan> reportPlans(PrescriptionList list) {
        return listRepository.reportPlans(list.getPatientId(), list.getHospitalizationId(), list.getId());
    }

    @Transactional(transactionManager = "medCommandTransactionManager", readOnly = true)
    public List<PrescriptionList> getByPatient(Long patientId) {
        return listRepository.findByPatientIdAndDeletedFalseOrderByCreatedAtDescIdDesc(patientId);
    }

    /**
     * Genuine read path: loads the list and emits {@code medication.list.view}
     * (#391 — mutations must not log a read event first; they use
     * {@link #loadById} instead).
     */
    @Transactional("medCommandTransactionManager")
    public PrescriptionList getById(UUID id) {
        PrescriptionList list = loadById(id);
        auditEmitter.emit("medication", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.USER_ACTIVITY)
                .module("medication")
                .functionalArea("prescription-list")
                .action("medication.list.view")
                .actionType(ActionType.VIEW)
                .target(new AuditEvent.AuditTarget("PrescriptionList", id.toString(),
                        list.getPatientId() == null ? null : list.getPatientId().toString()))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .source(AuditEvent.AuditSource.API)
                .build());
        return list;
    }

    /**
     * Loader without audit emission, for internal mutation paths.
     * readOnly: pure load — and this is why getById above stays read-write:
     * the VIEW emit must run in a writable tx (the emitter skips read-only).
     */
    @Transactional(transactionManager = "medCommandTransactionManager", readOnly = true)
    public PrescriptionList loadById(UUID id) {
        PrescriptionList list = listRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Prescription list not found: " + id));
        if (Boolean.TRUE.equals(list.getDeleted())) {
            throw new NotFoundException("Prescription list not found: " + id);
        }
        return list;
    }

    private Long patientDepartment(Long patientId) {
        try {
            return misService.getPatient(patientId).map(com.superhumans.mis.dto.PatientDTO::getDepartmentId).orElse(null);
        } catch (RuntimeException unavailable) {
            log.warn("MIS patient department unavailable during prescription list creation: patientId={}", patientId);
            return null;
        }
    }

    @Transactional("medCommandTransactionManager")
    public PrescriptionList create(Long patientId) {
        lockAndRequireNoActiveList(patientId);
        return createNewList(patientId);
    }

    private void lockAndRequireNoActiveList(Long patientId) {
        patientListLock.lock(patientId);
        List<PrescriptionList> existing = listRepository.findByPatientIdAndDeletedFalseOrderByCreatedAtDescIdDesc(patientId);
        boolean hasOpen = existing.stream().anyMatch(list -> !list.isFinished());
        if (hasOpen) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Пацієнт вже має активний листок призначень");
        }
    }

    @Transactional("medCommandTransactionManager")
    public void reopenImport(UUID id, Long patientId, Integer version, Long doctorId) {
        if (patientId == null || patientId <= 0 || version == null || doctorId == null || doctorId <= 0) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "Не вдалося перевірити дані відкриття листка.");
        }
        lockAndRequireNoActiveList(patientId);
        PrescriptionList list = loadById(id);
        if (!patientId.equals(list.getPatientId()) || !list.isFinished()
                || listRepository.importRevisions(patientId, id.toString()) == 0) {
            throw new DocumentLockedException("Відкрити можна лише закритий імпортований листок цього пацієнта.");
        }
        if (!version.equals(list.getVersion())) {
            throw new DocumentLockedException("Листок змінився. Оновіть архів і перевірте його ще раз.");
        }
        list.setStatus("Saved");
        list.setUpdatedBy(doctorId);
        listRepository.saveAndFlush(list);
        auditEmitter.emit("medication", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("medication")
                .functionalArea("prescription-list")
                .action("medication.list.reopen")
                .actionType(ActionType.UPDATE)
                .target(new AuditEvent.AuditTarget("PrescriptionList", id.toString(), patientId.toString()))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditChanges.statusChanged("Finished", "Saved")))
                .source(AuditEvent.AuditSource.API)
                .build());
    }

    private PrescriptionList createNewList(Long patientId) {
        PrescriptionList list = PrescriptionList.builder()
                .patientId(patientId)
                .departmentId(patientDepartment(patientId))
                .documentName("\u041B\u0438\u0441\u0442\u043E\u043A \u043B\u0456\u043A\u0430\u0440\u0441\u044C\u043A\u0438\u0445 \u043F\u0440\u0438\u0437\u043D\u0430\u0447\u0435\u043D\u044C")
                .status("Saved")
                .build();
        list.setCreatedBy(0L);
        list.setUpdatedBy(0L);
        list = listRepository.save(list);
        log.info("Prescription list created: id={}, patientId={}", list.getId(), patientId);
        final UUID createdListId = list.getId();
        auditEmitter.emit("medication", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("medication")
                .functionalArea("prescription-list")
                .action("medication.list.create")
                .actionType(ActionType.CREATE)
                .target(new AuditEvent.AuditTarget("PrescriptionList", createdListId.toString(),
                        patientId == null ? null : patientId.toString()))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditChanges.fieldChanged("listFields", DataClass.CLINICAL)))
                .source(AuditEvent.AuditSource.API)
                .build());
        return list;
    }

    @Transactional("medCommandTransactionManager")
    public PrescriptionList update(UUID id, String documentName) {
        PrescriptionList list = loadById(id);
        if (list.isFinished()) {
            throw new DocumentLockedException("Листок завершено — зміни заборонені");
        }
        if (documentName != null) {
            list.setDocumentName(documentName);
        }
        list.setUpdatedBy(0L);
        return listRepository.save(list);
    }

    // #363: acquireLock/releaseLock were deleted. They had no caller in src/main,
    // and reviving them would have been worse than dead code: acquireLock stored
    // the user id in the STATUS column (list.setStatus(userId.toString())),
    // corrupting the 'Saved'/'Finished' state machine. Concurrent editing is
    // guarded by @Version optimistic locking (BaseEntity) - a lost update between
    // two editors surfaces as HTTP 409 VERSION_CONFLICT, pinned by
    // PrescriptionRepositoryTest.

    @Transactional("medCommandTransactionManager")
    public void close(UUID id) {
        PrescriptionList list = loadById(id);
        if (list.isFinished()) {
            throw new DocumentLockedException("Document is already closed");
        }
        String previousStatus = list.getStatus();
        list.setStatus("Finished");
        list.setUpdatedBy(0L);
        listRepository.save(list);
        log.info("Prescription list closed: id={}", id);
        auditEmitter.emit("medication", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("medication")
                .functionalArea("prescription-list")
                .action("medication.list.close")
                .actionType(ActionType.CLOSE)
                .target(new AuditEvent.AuditTarget("PrescriptionList", id.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditChanges.statusChanged(previousStatus, "Finished")))
                .source(AuditEvent.AuditSource.API)
                .build());
    }

    @Transactional("medCommandTransactionManager")
    public void delete(UUID id) {
        PrescriptionList list = loadById(id);
        list.setDeleted(true);
        listRepository.save(list);
        log.info("Prescription list deleted (soft): id={}", id);
        auditEmitter.emit("medication", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("medication")
                .functionalArea("prescription-list")
                .action("medication.list.delete")
                .actionType(ActionType.DELETE)
                .target(new AuditEvent.AuditTarget("PrescriptionList", id.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(new AuditEvent.AuditChange("isDeleted", AuditEvent.ChangeType.SET,
                        DataClass.IDENTIFIER, false, true)))
                .source(AuditEvent.AuditSource.API)
                .build());
    }
}
