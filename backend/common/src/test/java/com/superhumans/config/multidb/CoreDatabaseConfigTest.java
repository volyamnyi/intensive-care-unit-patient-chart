package com.superhumans.config.multidb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.superhumans.equipment.EquipmentFeatureGate;
import com.superhumans.equipment.EquipmentProvenance;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class CoreDatabaseConfigTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private EquipmentFeatureGate gate(boolean enabled) {
        return new EquipmentFeatureGate(new EquipmentProvenance.Decision(
                enabled, EquipmentProvenance.BRANCH_REF, enabled ? SHA : "", enabled ? "OK" : "METADATA_OFF"));
    }

    @Test
    void selectsTheEquipmentRootOnlyWhenTheGateIsOn() {
        DataSource dataSource = mock(DataSource.class);
        CoreDatabaseConfig config = new CoreDatabaseConfig();

        assertThat(config.coreLiquibase(dataSource, gate(true)).getChangeLog())
                .endsWith("db.changelog-master-core-equipment.yaml");
        assertThat(config.coreLiquibase(dataSource, gate(false)).getChangeLog())
                .endsWith("db.changelog-master-core.yaml");
    }
}