package com.superhumans.medicationsheet.service;

import static com.superhumans.medicationsheet.service.DrugInteractionImportService.LAST_IMPORT_KEY;

import java.util.Optional;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.stereotype.Component;

interface CatalogMetadata {
    Optional<String> lastImport();

    void recordImport(String timestamp);

    @Component
    final class SqlServer implements CatalogMetadata {
        private final EntityManager med;

        SqlServer(@Qualifier("medEntityManagerFactory") EntityManagerFactory factory) {
            med = SharedEntityManagerCreator.createSharedEntityManager(factory);
        }

        @Override
        public Optional<String> lastImport() {
            return Optional.ofNullable((String) med.createNativeQuery(
                    "SELECT setting_value FROM llp.catalog_metadata WHERE setting_key=?1", String.class)
                    .setParameter(1, LAST_IMPORT_KEY).getSingleResultOrNull());
        }

        @Override
        public void recordImport(String timestamp) {
            int updated = med.createNativeQuery("UPDATE llp.catalog_metadata WITH (UPDLOCK,HOLDLOCK) "
                    + "SET setting_value=?1 WHERE setting_key=?2")
                    .setParameter(1, timestamp).setParameter(2, LAST_IMPORT_KEY).executeUpdate();
            if (updated == 0) {
                med.createNativeQuery("INSERT llp.catalog_metadata(setting_key,setting_value) VALUES (?1,?2)")
                        .setParameter(1, LAST_IMPORT_KEY).setParameter(2, timestamp).executeUpdate();
            }
        }
    }
}
