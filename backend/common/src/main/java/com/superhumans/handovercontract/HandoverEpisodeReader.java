package com.superhumans.handovercontract;

import java.util.Optional;
import java.util.UUID;

/** Read-only cross-module identity contract; no feature repositories cross this boundary. */
public interface HandoverEpisodeReader {
    record Episode(UUID id, long patientId, UUID departmentId, UUID hospitalizationId,
            int version, String status, String ward, String bed) {}

    Optional<Episode> find(UUID episodeId);
}
