package com.superhumans.handovercontract;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only medication-sheet contract for shift handover. The handover module never mutates a
 * prescription list; it only reads the active list and freezes a snapshot on submit.
 */
public interface HandoverPrescriptionDirectory {
    record ListRef(UUID id, long patientId, String patientName, long departmentId, UUID hospitalizationId,
            String documentName, String status, int version, int itemCount) {}

    record Item(UUID id, String medicineName, String method, String regime, String status, String schedule) {}

    record ListSnapshot(UUID id, long patientId, String patientName, long departmentId, UUID hospitalizationId,
            String documentName, String status, int version, List<Item> items) {}

    List<ListRef> listActiveByDepartment(long departmentId);

    Optional<ListSnapshot> load(UUID listId);
}