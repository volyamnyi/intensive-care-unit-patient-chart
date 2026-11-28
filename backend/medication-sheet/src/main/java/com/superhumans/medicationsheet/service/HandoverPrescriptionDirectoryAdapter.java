package com.superhumans.medicationsheet.service;

import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import com.superhumans.medicationsheet.entity.PrescriptionItem;
import com.superhumans.medicationsheet.entity.PrescriptionList;
import com.superhumans.medicationsheet.repository.PrescriptionItemRepository;
import com.superhumans.medicationsheet.repository.PrescriptionListRepository;
import com.superhumans.mis.MisService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Read-only bridge from the medication sheet into shift handover; no prescription is changed. */
@Service
public class HandoverPrescriptionDirectoryAdapter implements HandoverPrescriptionDirectory {
    private static final String FINISHED = "Finished";

    private final PrescriptionListRepository lists;
    private final PrescriptionItemRepository items;
    private final MisService mis;
    private volatile Map<Long, String> names = Map.of();
    private volatile long namesLoadedAt;
    private static final long NAMES_TTL_NANOS = 5 * 60 * 1_000_000_000L;

    public HandoverPrescriptionDirectoryAdapter(PrescriptionListRepository lists,
            PrescriptionItemRepository items, MisService mis) {
        this.lists = lists;
        this.items = items;
        this.mis = mis;
    }

    @Override
    public List<ListRef> listActiveByDepartment(long departmentId) {
        Map<Long, String> names = patientNames();
        return lists.findByDepartmentIdAndDeletedFalseAndStatusNotOrderByCreatedAtDescIdDesc(departmentId, FINISHED)
                .stream()
                .map(list -> new ListRef(list.getId(), list.getPatientId(), names.get(list.getPatientId()),
                        departmentId, list.getHospitalizationId(), list.getDocumentName(), list.getStatus(),
                        list.getVersion() == null ? 0 : list.getVersion(), itemCount(list.getId())))
                .toList();
    }

    @Override
    public Optional<ListSnapshot> load(UUID listId) {
        return lists.findById(listId)
                .filter(list -> !Boolean.TRUE.equals(list.getDeleted()))
                .map(list -> new ListSnapshot(list.getId(), list.getPatientId(),
                        patientNames().get(list.getPatientId()), list.getDepartmentId() == null ? 0 : list.getDepartmentId(),
                        list.getHospitalizationId(), list.getDocumentName(), list.getStatus(),
                        list.getVersion() == null ? 0 : list.getVersion(), itemSnapshots(list.getId())));
    }

    private int itemCount(UUID listId) {
        return items.findByListIdAndDeletedFalseOrderBySortOrderAscIdAsc(listId).size();
    }

    private List<Item> itemSnapshots(UUID listId) {
        return items.findByListIdAndDeletedFalseOrderBySortOrderAscIdAsc(listId).stream()
                .map(this::item)
                .toList();
    }

    private Item item(PrescriptionItem item) {
        return new Item(item.getId(), item.getMedicineName(), item.getMedicineMethod(), item.getRegime(),
                item.getStatus(), item.getRegime());
    }

    private Map<Long, String> patientNames() {
        if (namesLoadedAt != 0 && System.nanoTime() - namesLoadedAt <= NAMES_TTL_NANOS) {
            return names;
        }
        Map<Long, String> next = new HashMap<>();
        try {
            for (var patient : mis.getAllPatients()) {
                if (patient.getId() != null && patient.getFullName() != null) {
                    next.put(patient.getId(), patient.getFullName());
                }
            }
        } catch (RuntimeException unavailable) {
            // The handover page still works with the patient number only.
        }
        names = Map.copyOf(next);
        namesLoadedAt = System.nanoTime();
        return names;
    }
}