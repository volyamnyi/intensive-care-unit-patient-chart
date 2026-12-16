package com.superhumans.medicationsheet.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.stereotype.Component;

/**
 * SQL Server key-range lock on the patient index. The lock is held by the
 * same medication transaction that inserts the list, so a concurrent create
 * waits and then observes the committed active list.
 */
@Component
public final class SqlServerPatientListLock implements PatientListLock {
    private final EntityManager med;

    public SqlServerPatientListLock(@Qualifier("medEntityManagerFactory") EntityManagerFactory factory) {
        this.med = SharedEntityManagerCreator.createSharedEntityManager(factory);
    }

    @Override
    public void lock(Long patientId) {
        if (patientId == null) {
            return;
        }
        med.createNativeQuery("""
                SELECT id FROM llp.prescription_lists WITH (UPDLOCK, HOLDLOCK)
                WHERE patient_id = ?1
                """).setParameter(1, patientId).getResultList();
    }
}
