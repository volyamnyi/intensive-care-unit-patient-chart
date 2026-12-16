package com.superhumans.medicationsheet.sqlserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.superhumans.config.multidb.MedicationDatabaseConfig;
import com.superhumans.config.multidb.MedicationSqlServerLab;
import java.sql.SQLException;
import javax.sql.DataSource;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

@SpringJUnitConfig(MedicationDatabaseConfig.class)
@ActiveProfiles(MedicationSqlServerLab.PROFILE)
@EnabledIfSystemProperty(named = "llp.transfer", matches = "true")
class LabTransferTest {
    @Autowired
    @Qualifier("medDataSource")
    private DataSource destination;

    @Test
    void resumePartialSnapshotAndRefuseConflict() throws Exception {
        String password = System.getenv("LLP_FIXTURE_PASSWORD");
        if (password == null || !password.matches("LaB9![a-f0-9]{48}")) {
            throw new IllegalStateException("Missing fixture credentials");
        }
        var fixture = new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:15433/llp_fixture",
                "llp_fixture", password);
        // Only the ephemeral PG source uses the historical changelog.
        var sourceSchema = new SpringLiquibase();
        sourceSchema.setDataSource(fixture);
        sourceSchema.setChangeLog("classpath:/db/changelog/db.changelog-master-med.yaml");
        sourceSchema.afterPropertiesSet();
        try (var pg = fixture.getConnection(); var sql = destination.getConnection()) {
            pg.setAutoCommit(false);
            sql.setAutoCommit(false);
            try (var seed = pg.createStatement(); var tamper = sql.createStatement()) {
                seed.execute("""
                        INSERT INTO prescription_lists(id,patient_id,document_name,version,is_deleted)
                        VALUES (gen_random_uuid(),-101,'Листок № 1',9,NULL);
                        INSERT INTO prescription_items(id,list_id,medicine_name,medicine_category_id)
                        SELECT id,id,'Синтетика',7 FROM prescription_lists;
                        INSERT INTO prescription_item_days(id,item_id,day_date)
                        SELECT id,id,DATE '2026-10-25' FROM prescription_items;
                        INSERT INTO prescription_item_days(id,item_id,day_date,is_deleted)
                        SELECT gen_random_uuid(),id,DATE '2026-10-25',true FROM prescription_items;
                        INSERT INTO prescription_day_parts(id,day_id,period,is_planned,dose)
                        SELECT id,id,'morning',true,'тест' FROM prescription_item_days WHERE NOT is_deleted;
                        INSERT INTO prescription_executions(id,day_part_id,executed_by,requires_2p_auth,
                            second_person_id,administered_at,administered_at_manual,comment)
                        SELECT id,id,gen_random_uuid(),true,gen_random_uuid(),
                            TIMESTAMP '2026-10-25 03:15:11.123456',true,'' FROM prescription_day_parts;
                        INSERT INTO prescription_signatures(id,item_id,user_id,role)
                        SELECT id,id,gen_random_uuid(),'DOCTOR' FROM prescription_items;
                        INSERT INTO vital_sign_lists(id,prescription_list_id) SELECT id,id FROM prescription_lists;
                        INSERT INTO vital_sign_days(id,vital_list_id,day_date) SELECT id,id,CURRENT_DATE FROM vital_sign_lists;
                        INSERT INTO vital_sign_entries(id,day_id,period,temperature,pain_score)
                        SELECT id,id,'night',36.7,0 FROM vital_sign_days;
                        INSERT INTO drug_interaction_drugs(id,atc_code,ukrainian_raw,confidence)
                        VALUES (gen_random_uuid(),'A01AA01','Альфа',0.985),(gen_random_uuid(),'B01AB02','Бета',NULL);
                        INSERT INTO drug_interaction_pairs(id,drug_a_atc,drug_b_atc,severity,interaction,row_hash)
                        VALUES (gen_random_uuid(),'A01AA01','B01AB02','medium','Тестова пара',repeat('a',64));
                        INSERT INTO audit_outbox(audit_id,payload,payload_hash,relay_status,delivered_at)
                        VALUES (gen_random_uuid(),'{"synthetic":true}',repeat('b',64),'DELIVERED',now());
                        """);
                int all = LabSnapshotCopy.TABLES.size();
                assertThat(LabSnapshotCopy.copy(pg, sql, 3, false)).isEqualTo(4);
                var checkpoint = sql.setSavepoint();
                LabSnapshotCopy.copy(pg, sql, all, false);
                sql.rollback(checkpoint);
                assertThat(LabSnapshotCopy.copy(pg, sql, all, false)).isEqualTo(10);
                assertThat(LabSnapshotCopy.copy(pg, sql, all, false)).isZero();
                assertThat(LabSnapshotCopy.copy(pg, sql, all, true)).isZero();
                tamper.executeUpdate("UPDATE llp.prescription_lists SET version=10 WHERE patient_id=-101");
                assertThatThrownBy(() -> LabSnapshotCopy.copy(pg, sql, all, true))
                        .isInstanceOf(SQLException.class).hasMessageContaining("Conflicting row");
            } finally {
                sql.rollback();
                pg.rollback();
            }
        }
    }
}
