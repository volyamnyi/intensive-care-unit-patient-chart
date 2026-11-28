package com.superhumans.handovercontract;

import java.util.List;
import java.util.UUID;

/** Read-only cross-module directory of departments already present on clinical episodes. */
public interface HandoverDepartmentReader {
    record Department(UUID id, long activeEpisodes) {}

    List<Department> list();
}