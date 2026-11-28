package com.superhumans.handovercontract;

import java.util.List;
import java.util.UUID;

/** Read-only cross-module directory of active episodes for handover selection. */
public interface HandoverEpisodeDirectory {
    record Episode(UUID id, long patientId, String patientName, String ward, String bed, String status, int version) {
        public Episode(UUID id, long patientId, String ward, String bed, String status, int version) {
            this(id, patientId, null, ward, bed, status, version);
        }
    }

    List<Episode> listActiveByDepartment(UUID departmentId);
}