package com.superhumans.medicationsheet.service;

/**
 * Serializes creation of a prescription list for one patient.
 *
 * <p>SQL Server needs an explicit key-range lock because the schema has no
 * unique constraint on an active patient list (owner decision). PostgreSQL
 * keeps its current optimistic behaviour; this port is a no-op there.
 */
public interface PatientListLock {
    void lock(Long patientId);
}
