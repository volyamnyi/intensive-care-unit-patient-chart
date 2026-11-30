package com.superhumans.shifthandover.service;

import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Test-only prescription-list directory; the shift handover never reads ICU episodes. */
final class StubHandoverPrescriptionDirectory implements HandoverPrescriptionDirectory {
    private final Map<UUID, ListSnapshot> lists = new LinkedHashMap<>();

    StubHandoverPrescriptionDirectory add(UUID id, long patientId, long misDepartmentId, String status, int version) {
        lists.put(id, new ListSnapshot(id, patientId, "Пацієнт " + patientId, misDepartmentId, UUID.randomUUID(),
                "Листок " + id, status, version, List.of(new Item(UUID.randomUUID(), "Синтетичний препарат",
                        "внутрішньовенно", "1 раз", "ACTIVE", "08:00"))));
        return this;
    }

    StubHandoverPrescriptionDirectory remove(UUID id) {
        lists.remove(id);
        return this;
    }

    @Override
    public List<ListRef> listActiveByDepartment(long misDepartmentId) {
        List<ListRef> result = new ArrayList<>();
        for (ListSnapshot list : lists.values()) {
            if (list.departmentId() == misDepartmentId && !"Finished".equals(list.status())) {
                result.add(new ListRef(list.id(), list.patientId(), list.patientName(), list.departmentId(),
                        list.hospitalizationId(), list.documentName(), list.status(), list.version(),
                        list.items().size()));
            }
        }
        return List.copyOf(result);
    }

    @Override
    public Optional<ListSnapshot> load(UUID listId) {
        return Optional.ofNullable(lists.get(listId));
    }
}