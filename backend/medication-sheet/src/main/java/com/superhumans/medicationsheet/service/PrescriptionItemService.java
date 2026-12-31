package com.superhumans.medicationsheet.service;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.hibernate.Hibernate;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.DataClass;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditActorResolver;
import com.superhumans.audit.AuditChanges;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.DomainAuditEmitter;
import com.superhumans.medicationsheet.entity.PrescriptionDayPart;
import com.superhumans.medicationsheet.entity.PrescriptionItem;
import com.superhumans.medicationsheet.legacy.Projection;
import com.superhumans.medicationsheet.entity.PrescriptionItemDay;
import com.superhumans.medicationsheet.entity.PrescriptionList;
import com.superhumans.exception.BusinessException;
import com.superhumans.exception.DocumentLockedException;
import com.superhumans.exception.ErrorCode;
import com.superhumans.exception.NotFoundException;
import com.superhumans.service.AuditService;
import com.superhumans.medicationsheet.repository.PrescriptionDayPartRepository;
import com.superhumans.medicationsheet.repository.PrescriptionItemDayRepository;
import com.superhumans.medicationsheet.repository.PrescriptionItemRepository;
import com.superhumans.medicationsheet.repository.PrescriptionListRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class PrescriptionItemService {
    private static final java.util.Set<String> METHODS = java.util.Set.of(
            "Пероральний",
            "Сублінгвальний",
            "Букальний (защічний)",
            "Ректальний",
            "Гастроентеральний (через зонд)",
            "Внутрішньовенний",
            "Внутрішньом’язовий",
            "Підшкірний",
            "Внутрішньошкірний",
            "Внутрішньоартеріальний",
            "Інтратекальний",
            "Епідуральний",
            "Внутрішньокістковий",
            "Внутрішньосуглобовий",
            "Внутрішньоплевральний",
            "Внутрішньочеревний (інтраперитонеальний)",
            "Нашкірний",
            "Трансдермальний",
            "Інгаляційний",
            "Назальний (інтраназальний)",
            "Очний",
            "Вушний",
            "Вагінальний",
            "Уретральний");


    PrescriptionItemRepository itemRepository;
    PrescriptionItemDayRepository dayRepository;
    PrescriptionDayPartRepository partRepository;
    PrescriptionListRepository listRepository;
    AuditService auditService;
    DomainAuditEmitter auditEmitter;

    @Transactional(transactionManager = "medCommandTransactionManager", readOnly = true)
    public List<PrescriptionItem> getByList(UUID listId) {
        List<PrescriptionItem> items = itemRepository.findByListIdAndDeletedFalseOrderBySortOrderAscIdAsc(listId);
        initializeNestedDays(items);
        return items;
    }

    /**
     * Creates a medicine item with its 21-day grid.
     *
     * @param medicineCategoryId the MIS medicine category resolved from the
     *     live MIS catalog by {@link MedicineCategoryResolver} before the write
     *     (never taken from the client). {@code null} means "category unknown"
     *     and keeps the second-nurse confirmation mandatory.
     */
    @Transactional("medCommandTransactionManager")
    public PrescriptionItem addItem(UUID listId, String medicineName, String atcCode, String method, String regime,
            Long medicineCategoryId) {
        return addItem(listId, medicineName, atcCode, method, regime, medicineCategoryId, null);
    }

    /**
     * Creates a medicine item with its 21-day grid.
     *
     * @param medicineCategoryId the MIS medicine category resolved from the
     *     live MIS catalog by {@link MedicineCategoryResolver} before the write
     *     (never taken from the client). {@code null} means "category unknown"
     *     and keeps the second-nurse confirmation mandatory.
     * @param medicinePackageName the MIS medicine package resolved from the
     *     live MIS catalog by {@link MedicineCategoryResolver} before the write
     *     (never taken from the client). {@code null} means "package unknown"
     *     and the row does not blink (not fail-closed).
     */
    @Transactional("medCommandTransactionManager")
    public PrescriptionItem addItem(UUID listId, String medicineName, String atcCode, String method, String regime,
            Long medicineCategoryId, String medicinePackageName) {
        return addItem(listId, medicineName, atcCode, method, regime, medicineCategoryId, medicinePackageName, null);
    }

    @Transactional("medCommandTransactionManager")
    public PrescriptionItem addItem(UUID listId, String medicineName, String atcCode, String method, String regime,
            Long medicineCategoryId, String medicinePackageName, String medicineCategoryName) {
        if (method == null || !METHODS.contains(method)) {
            throw new com.superhumans.exception.BadRequestException("Оберіть спосіб введення препарату зі списку");
        }
        PrescriptionList list = listRepository.findById(listId)
                .orElseThrow(() -> new NotFoundException("List not found: " + listId));
        requireNotFinished(list);

        int sortOrder = itemRepository.findByListIdAndDeletedFalseOrderBySortOrderAscIdAsc(listId)
                .stream().mapToInt(PrescriptionItem::getSortOrder).max().orElse(-1) + 1;

        PrescriptionItem item = PrescriptionItem.builder()
                .list(list)
                .medicineName(medicineName)
                .medicineAtcCode(normalizeAtc(atcCode))
                .medicineCategoryId(medicineCategoryId)
                .medicineCategoryName(medicineCategoryName)
                .medicinePackageName(normalizePackageName(medicinePackageName))
                .medicineMethod(method)
                .regime(regime)
                .status("Active")
                .sortOrder(sortOrder)
                .build();
        item.setCreatedBy(0L);
        item.setUpdatedBy(0L);
        item = itemRepository.save(item);

        // One batch per level (#429 item 3): 21 day inserts + 84 part inserts in
        // three statements instead of 105 round-trips. The audit fields are set
        // explicitly because FieldDefaults defaults are not applied to
        // builder-built instances.
        LocalDate startDate = LocalDate.now();
        List<PrescriptionItemDay> days = new ArrayList<>(21);
        for (int i = 0; i < 21; i++) {
            PrescriptionItemDay day = PrescriptionItemDay.builder()
                    .item(item)
                    .dayDate(startDate.plusDays(i))
                    .build();
            day.setCreatedBy(0L);
            day.setUpdatedBy(0L);
            days.add(day);
        }
        List<PrescriptionItemDay> persistedDays = dayRepository.saveAll(days);

        List<PrescriptionDayPart> parts = new ArrayList<>(84);
        for (PrescriptionItemDay day : persistedDays) {
            for (String period : List.of("morning", "day", "evening", "night")) {
                PrescriptionDayPart part = PrescriptionDayPart.builder()
                        .day(day)
                        .period(period)
                        .isPlanned(false)
                        .isPlannedFinished(false)
                        .isCompleted(false)
                        .isCompletedFinished(false)
                        .build();
                part.setCreatedBy(0L);
                part.setUpdatedBy(0L);
                parts.add(part);
            }
        }
        partRepository.saveAll(parts);
        log.info("Prescription item added: id={}, medicine={}, atc={}, category={}, package={}, 21 days created",
                item.getId(), medicineName, item.getMedicineAtcCode(), item.getMedicineCategoryId(),
                item.getMedicinePackageName());
        final UUID createdItemId = item.getId();
        auditEmitter.emit("medication", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("medication")
                .functionalArea("prescription-item")
                .action("medication.item.add")
                .actionType(ActionType.ITEM_ADD)
                .target(new AuditEvent.AuditTarget("PrescriptionItem", createdItemId.toString(), null))
                .parentTarget(new AuditEvent.AuditTarget("PrescriptionList", listId.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditChanges.fieldChanged("itemFields", DataClass.CLINICAL)))
                .affectedRecords(106)
                .source(AuditEvent.AuditSource.API)
                .build());
        return item;
    }

    @Transactional("medCommandTransactionManager")
    public void confirmRoute(UUID itemId, String method, Long physicianId) {
        if (method == null || !METHODS.contains(method) || physicianId == null || physicianId <= 0) {
            throw new com.superhumans.exception.BadRequestException("Оберіть спосіб введення зі списку та перевірте обліковий запис");
        }
        PrescriptionItem item = itemRepository.findByIdForUpdate(itemId)
                .orElseThrow(() -> new NotFoundException("Item not found: " + itemId));
        PrescriptionList list = item.getList();
        if (list == null || Boolean.TRUE.equals(item.getDeleted()) || Boolean.TRUE.equals(list.getDeleted())) {
            throw new NotFoundException("Item not found: " + itemId);
        }
        requireNotFinished(list);
        if (!Projection.PENDING_ROUTE.equals(item.getMedicineMethod())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "Спосіб введення вже визначено. Оновіть листок.");
        }
        item.setMedicineMethod(method);
        item.setUpdatedBy(physicianId);
        itemRepository.saveAndFlush(item);
        auditEmitter.emit("medication", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("medication").functionalArea("prescription-item")
                .action("medication.item.route.confirm").actionType(ActionType.UPDATE)
                .target(new AuditEvent.AuditTarget("PrescriptionItem", itemId.toString(), null))
                .parentTarget(new AuditEvent.AuditTarget("PrescriptionList", list.getId().toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditChanges.fieldChanged("medicineMethod", DataClass.CLINICAL)))
                .affectedRecords(1).source(AuditEvent.AuditSource.API).build());
    }

    /** Whitespace-trimmed, uppercase ATC; blank input stays null (free-text pick → IT notice path). */
    static String normalizeAtc(String atc) {
        if (atc == null) {
            return null;
        }
        String value = atc.trim().toUpperCase();
        return value.isEmpty() ? null : value;
    }

    /**
     * Exact MIS package name; a blank value stays null (never a synthetic '').
     * Unlike the ATC the value is NOT trimmed/case-folded - the row highlight
     * compares the exact MIS string captured at add time.
     */
    static String normalizePackageName(String medicinePackageName) {
        return medicinePackageName == null || medicinePackageName.isBlank() ? null : medicinePackageName;
    }

    /** Hard cap on the day grid — the 21-day design baseline plus expansion headroom. */
    static final int MAX_DAYS_PER_ITEM = 42;

    @Transactional("medCommandTransactionManager")
    public PrescriptionItemDay addDay(UUID itemId) {
        return addDays(itemId, 1, null);
    }

    @Transactional("medCommandTransactionManager")
    public PrescriptionItemDay addDays(UUID itemId, int count, LocalDate expectedEnd) {
        PrescriptionItem item = itemRepository.findByIdForUpdate(itemId)
                .orElseThrow(() -> new NotFoundException("Item not found: " + itemId));
        if (Boolean.TRUE.equals(item.getDeleted())) {
            throw new NotFoundException("Item not found: " + itemId);
        }
        requireNotFinished(item.getList());

        List<PrescriptionItemDay> existingDays = dayRepository.findByItemIdAndDeletedFalseOrderByDayDateAsc(itemId);
        if (count < 1) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "Вкажіть кількість днів від 1");
        }
        if (count > MAX_DAYS_PER_ITEM - existingDays.size()) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Досягнуто максимальну кількість днів призначення (" + MAX_DAYS_PER_ITEM + ")");
        }
        LocalDate nextDate = existingDays.stream()
                .map(PrescriptionItemDay::getDayDate)
                .max(java.util.Comparator.naturalOrder())
                .map(d -> d.plusDays(1))
                .orElse(LocalDate.now());

        if (expectedEnd != null && (existingDays.isEmpty() || !expectedEnd.equals(nextDate.minusDays(1)))) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Кінцева дата призначення змінилася. Перевірте оновлений листок.");
        }
        PrescriptionItemDay last = appendDay(item, nextDate);
        for (int i = 1; i < count; i++) {
            last = appendDay(item, nextDate.plusDays(i));
        }
        return last;
    }

    private PrescriptionItemDay appendDay(PrescriptionItem item, LocalDate nextDate) {
        UUID itemId = item.getId();
        PrescriptionItemDay day = createDay(item, nextDate);
        log.info("Prescription day added: itemId={}, dayDate={}", item.getId(), nextDate);
        final UUID createdDayId = day.getId();
        auditEmitter.emit("medication", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("medication")
                .functionalArea("prescription-day")
                .action("medication.item.day.add")
                .actionType(ActionType.DAY_ADD)
                .target(new AuditEvent.AuditTarget("PrescriptionItemDay", createdDayId.toString(), null))
                .parentTarget(new AuditEvent.AuditTarget("PrescriptionItem", itemId.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditChanges.fieldChanged("dayDate", DataClass.IDENTIFIER)))
                .affectedRecords(5)
                .source(AuditEvent.AuditSource.API)
                .build());
        return day;
    }

    @Transactional("medCommandTransactionManager")
    public void removeDay(UUID itemId, UUID dayId, Long userId) {
        // Serialize all removals for the item before checking the last-day invariant.
        PrescriptionItem item = itemRepository.findByIdForUpdate(itemId)
                .orElseThrow(() -> new NotFoundException("Item not found: " + itemId));
        if (Boolean.TRUE.equals(item.getDeleted())) {
            throw new NotFoundException("Item not found: " + itemId);
        }
        PrescriptionItemDay day = dayRepository.findById(dayId)
                .orElseThrow(() -> new NotFoundException("Day not found: " + dayId));
        if (Boolean.TRUE.equals(day.getDeleted())) {
            throw new NotFoundException("Day not found: " + dayId);
        }
        if (day.getItem() == null || !itemId.equals(day.getItem().getId())) {
            throw new NotFoundException("Day not found: " + dayId);
        }
        requireNotFinished(item.getList());

        boolean hasExecuted = day.getDayParts() != null && day.getDayParts().stream()
                .anyMatch(p -> Boolean.TRUE.equals(p.getIsCompleted()) || Boolean.TRUE.equals(p.getIsCompletedFinished()));
        if (hasExecuted) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "День містить виконані призначення, видалення неможливе");
        }

        // The row must keep at least one day: removing the last remaining day
        // would leave a medicine row with zero columns.
        List<PrescriptionItemDay> remaining =
                dayRepository.findByItemIdAndDeletedFalseOrderByDayDateAsc(itemId);
        if (remaining.size() <= 1) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Неможливо видалити останній день призначення");
        }

        day.setDeleted(true);
        day.setUpdatedBy(userId);
        dayRepository.save(day);
        auditService.logAction("PrescriptionItemDay", day.getId(), "REMOVE", userId);
        auditEmitter.emit("medication", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("medication")
                .functionalArea("prescription-day")
                .action("medication.item.day.remove")
                .actionType(ActionType.DAY_REMOVE)
                .target(new AuditEvent.AuditTarget("PrescriptionItemDay", dayId.toString(), null))
                .parentTarget(new AuditEvent.AuditTarget("PrescriptionItem", itemId.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(new AuditEvent.AuditChange("isDeleted", AuditEvent.ChangeType.SET,
                        DataClass.IDENTIFIER, false, true)))
                .source(AuditEvent.AuditSource.API)
                .build());
        log.info("Prescription day removed: itemId={}, dayId={}", itemId, dayId);
    }

    private PrescriptionItemDay createDay(PrescriptionItem item, LocalDate dayDate) {
        PrescriptionItemDay day = PrescriptionItemDay.builder()
                .item(item)
                .dayDate(dayDate)
                .build();
        day.setCreatedBy(0L);
        day.setUpdatedBy(0L);
        day = dayRepository.save(day);

        for (String period : List.of("morning", "day", "evening", "night")) {
            PrescriptionDayPart part = PrescriptionDayPart.builder()
                    .day(day)
                    .period(period)
                    .isPlanned(false)
                    .isPlannedFinished(false)
                    .isCompleted(false)
                    .isCompletedFinished(false)
                    .build();
            part.setCreatedBy(0L);
            part.setUpdatedBy(0L);
            partRepository.save(part);
        }
        return day;
    }

    @Transactional("medCommandTransactionManager")
    public void removeItem(UUID itemId) {
        PrescriptionItem item = itemRepository.findById(itemId)
                .orElseThrow(() -> new NotFoundException("Item not found: " + itemId));
        if (Boolean.TRUE.equals(item.getDeleted())) {
            throw new NotFoundException("Item not found: " + itemId);
        }
        requireNotFinished(item.getList());
        item.setDeleted(true);
        item.setUpdatedBy(0L);
        itemRepository.save(item);
        final UUID removedListId = item.getList() == null ? null : item.getList().getId();
        auditEmitter.emit("medication", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("medication")
                .functionalArea("prescription-item")
                .action("medication.item.remove")
                .actionType(ActionType.ITEM_REMOVE)
                .target(new AuditEvent.AuditTarget("PrescriptionItem", itemId.toString(), null))
                .parentTarget(removedListId == null ? null
                        : new AuditEvent.AuditTarget("PrescriptionList", removedListId.toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(List.of(AuditChanges.statusChanged("ACTIVE", "DELETED")))
                .source(AuditEvent.AuditSource.API)
                .build());
    }

    @Transactional("medCommandTransactionManager")
    public PrescriptionDayPart getDayPart(UUID dayPartId) {
        return partRepository.findById(dayPartId)
                .orElseThrow(() -> new NotFoundException("Day part not found: " + dayPartId));
    }

    @Transactional("medCommandTransactionManager")
    public PrescriptionDayPart planDose(UUID dayPartId, String dose, UUID doctorId, Long userId) {
        PrescriptionDayPart part = getDayPart(dayPartId);
        requireNotFinished(part);
        if (Boolean.TRUE.equals(part.getIsCompleted()) || Boolean.TRUE.equals(part.getIsCompletedFinished())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Виконане призначення не може бути переплановане");
        }
        part.setDose(dose);
        part.setIsPlanned(true);
        // Re-planning a cancelled dose («Відмінити препарат») returns it to Scheduled:
        // the cancel flag must be cleared, otherwise the cell keeps rendering «Відмінено».
        part.setIsPlannedFinished(false);
        part.setDoctorName(doctorId.toString());
        part.setUpdatedBy(userId);
        PrescriptionDayPart saved = partRepository.save(part);
        auditService.logAction("PrescriptionDayPart", saved.getId(), "PLAN", userId);
        emitDayPart(saved.getId(), "medication.dose.plan", ActionType.PLAN,
                List.of(AuditChanges.fieldChanged("dose", DataClass.CLINICAL)));
        return saved;
    }

    // #359: markCompleted and markCompletedFinished used to live here. Both set a
    // completion flag without the two-person contract and neither was reachable
    // from a controller; completing a dose now has exactly one path -
    // PrescriptionExecutionService.execute. Their absence is pinned by
    // PrescriptionItemServiceTest.

    @Transactional("medCommandTransactionManager")
    public PrescriptionDayPart markPlannedFinished(UUID dayPartId, UUID doctorId, Long userId) {
        PrescriptionDayPart part = getDayPart(dayPartId);
        requireNotFinished(part);
        if (Boolean.TRUE.equals(part.getIsCompleted()) || Boolean.TRUE.equals(part.getIsCompletedFinished())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Виконане призначення не може бути відмінене");
        }
        if (!Boolean.TRUE.equals(part.getIsPlanned())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Незаплановане призначення не може бути відмінене");
        }
        if (Boolean.TRUE.equals(part.getIsPlannedFinished())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Призначення вже відмінене");
        }
        part.setIsPlannedFinished(true);
        part.setDoctorName(doctorId.toString());
        part.setUpdatedBy(userId);
        PrescriptionDayPart saved = partRepository.save(part);
        auditService.logAction("PrescriptionDayPart", saved.getId(), "CANCEL", userId);
        emitDayPart(saved.getId(), "medication.dose.cancel", ActionType.CANCEL,
                List.of(AuditChanges.statusChanged("PLANNED", "CANCELLED")));
        return saved;
    }

    @Transactional("medCommandTransactionManager")
    public PrescriptionDayPart restoreToPlanned(UUID dayPartId, UUID doctorId, Long userId) {
        PrescriptionDayPart part = getDayPart(dayPartId);
        requireNotFinished(part);
        if (Boolean.TRUE.equals(part.getIsCompleted()) || Boolean.TRUE.equals(part.getIsCompletedFinished())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Виконане призначення не може бути повернене у заплановані");
        }
        if (!Boolean.TRUE.equals(part.getIsPlannedFinished())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Призначення не у статусі «Відмінено», повернення неможливе");
        }
        part.setIsPlanned(true);
        part.setIsPlannedFinished(false);
        part.setDoctorName(doctorId.toString());
        part.setUpdatedBy(userId);
        PrescriptionDayPart saved = partRepository.save(part);
        auditService.logAction("PrescriptionDayPart", saved.getId(), "REPLAN", userId);
        emitDayPart(saved.getId(), "medication.dose.replan", ActionType.PLAN,
                List.of(AuditChanges.statusChanged("CANCELLED", "PLANNED")));
        return saved;
    }

    @Transactional("medCommandTransactionManager")
    public PrescriptionDayPart cancelAssignment(UUID dayPartId, Long userId) {
        PrescriptionDayPart part = getDayPart(dayPartId);
        requireNotFinished(part);
        if (Boolean.TRUE.equals(part.getIsCompleted()) || Boolean.TRUE.equals(part.getIsCompletedFinished())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Виконане призначення не може бути відмінене");
        }
        // «Відмінити це призначення»: reset exactly this period cell to the
        // unplanned (white) zero-state. Sibling cells are untouched — the caller
        // addresses them by their own dayPartId.
        part.setIsPlanned(false);
        part.setIsPlannedFinished(false);
        part.setDose(null);
        part.setIsCompleted(false);
        part.setIsCompletedFinished(false);
        part.setDoctorName(null);
        part.setNurseName(null);
        part.setUpdatedBy(userId);
        PrescriptionDayPart saved = partRepository.save(part);
        auditService.logAction("PrescriptionDayPart", saved.getId(), "CANCEL_ASSIGNMENT", userId);
        emitDayPart(saved.getId(), "medication.dose.unassign", ActionType.UNASSIGN,
                List.of(AuditChanges.statusChanged("PLANNED", "UNPLANNED")));
        return saved;
    }

    /** A closed ("Finished") medication sheet is immutable — mirrors the ICU day lock. */
    private static void requireNotFinished(PrescriptionList list) {
        if (list != null && list.isFinished()) {
            throw new DocumentLockedException("Листок завершено — зміни заборонені");
        }
    }

    private static void requireNotFinished(PrescriptionDayPart part) {
        PrescriptionItemDay day = part.getDay();
        if (day == null || day.getItem() == null) {
            return;
        }
        requireNotFinished(day.getItem().getList());
    }

    private void emitDayPart(UUID dayPartId, String action, ActionType type,
            List<AuditEvent.AuditChange> changes) {
        PrescriptionDayPart part = partRepository.findById(dayPartId).orElse(null);
        final AuditEvent.AuditTarget dayTarget;
        final AuditEvent.AuditTarget itemTarget;
        if (part != null && part.getDay() != null) {
            dayTarget = new AuditEvent.AuditTarget("PrescriptionItemDay",
                    part.getDay().getId().toString(), null);
            itemTarget = part.getDay().getItem() == null ? null : new AuditEvent.AuditTarget(
                    "PrescriptionItem", part.getDay().getItem().getId().toString(), null);
        } else {
            dayTarget = null;
            itemTarget = null;
        }
        auditEmitter.emit("medication", () -> AuditEvent.builder()
                .actor(AuditActorResolver.fromCurrentContext())
                .eventClass(EventClass.BUSINESS)
                .module("medication")
                .functionalArea("dose")
                .action(action)
                .actionType(type)
                .target(new AuditEvent.AuditTarget("PrescriptionDayPart", dayPartId.toString(), null))
                .parentTarget(dayTarget)
                .relatedEntities(itemTarget == null ? List.of() : List.of(itemTarget))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .changes(changes)
                .source(AuditEvent.AuditSource.API)
                .build());
    }

    // readOnly: pure derived query, no audit emit (#391).
    @Transactional(transactionManager = "medCommandTransactionManager", readOnly = true)
    public List<PrescriptionItemDay> getDays(UUID itemId) {
        return dayRepository.findByItemIdAndDeletedFalseOrderByDayDateAsc(itemId);
    }

    @Transactional(transactionManager = "medCommandTransactionManager", readOnly = true)
    public PrescriptionItem getListItem(UUID itemId) {
        PrescriptionItem item = itemRepository.findById(itemId)
                .orElseThrow(() -> new NotFoundException("Item not found: " + itemId));
        if (Boolean.TRUE.equals(item.getDeleted())) {
            throw new NotFoundException("Item not found: " + itemId);
        }
        item.getList();
        initializeNestedDays(List.of(item));
        return item;
    }

    private void initializeNestedDays(List<PrescriptionItem> items) {
        items.forEach(item -> {
            Hibernate.initialize(item.getDays());
            item.getDays().forEach(day -> Hibernate.initialize(day.getDayParts()));
        });
    }
}
