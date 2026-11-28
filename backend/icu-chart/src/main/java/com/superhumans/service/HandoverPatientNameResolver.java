package com.superhumans.service;

import com.superhumans.mis.MisService;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Read-only MIS name lookup for handover displays. The MIS roster is loaded at most once per TTL;
 * an unavailable MIS never fails the handover page — the UI then shows the patient number only.
 */
@Service
public class HandoverPatientNameResolver {
    private static final long TTL_NANOS = 5 * 60 * 1_000_000_000L;

    private final MisService mis;
    private volatile Map<Long, String> names = Map.of();
    private volatile long loadedAt;

    public HandoverPatientNameResolver(MisService mis) {
        this.mis = mis;
    }

    public String name(long patientId) {
        try {
            if (loadedAt == 0 || System.nanoTime() - loadedAt > TTL_NANOS) {
                refresh();
            }
            return names.get(patientId);
        } catch (RuntimeException unavailable) {
            names = Map.of();
            loadedAt = System.nanoTime();
            return null;
        }
    }

    private synchronized void refresh() {
        Map<Long, String> next = new HashMap<>();
        for (var patient : mis.getAllPatients()) {
            if (patient.getId() != null && patient.getFullName() != null && !patient.getFullName().isBlank()) {
                next.put(patient.getId(), patient.getFullName());
            }
        }
        names = Map.copyOf(next);
        loadedAt = System.nanoTime();
    }
}