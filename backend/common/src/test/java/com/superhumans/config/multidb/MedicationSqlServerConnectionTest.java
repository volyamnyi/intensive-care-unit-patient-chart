package com.superhumans.config.multidb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class MedicationSqlServerConnectionTest {
    private static final String URL = "jdbc:sqlserver://127.0.0.1:11433;"
            + "databaseName=LLPLab;encrypt=true;trustServerCertificate=true";
    private static final Map<String, String> CONFIG = Map.of(
            "APP_MIS_DB_URL", URL,
            "APP_MIS_DB_USERNAME", "llp_test",
            "APP_MIS_DB_PASSWORD", "synthetic-canary");

    @Test
    void acceptsLocalDockerAndRealMisConfigurations() {
        var local = MedicationSqlServerConnection.validate(CONFIG::get);
        assertThat(local.url()).isEqualTo(URL);
        assertThat(local.user()).isEqualTo("llp_test");
        assertThat(local.password()).isEqualTo("synthetic-canary");

        var prod = new HashMap<>(CONFIG);
        prod.put("APP_MIS_DB_URL", "jdbc:sqlserver://sql.example.internal:1433;"
                + "databaseName=DoctorEleks;encrypt=true;trustServerCertificate=false");
        assertThat(MedicationSqlServerConnection.validate(prod::get).url())
                .contains("databaseName=DoctorEleks");

        var noTrustFlag = new HashMap<>(CONFIG);
        noTrustFlag.put("APP_MIS_DB_URL", "jdbc:sqlserver://sql.example.internal;"
                + "databaseName=DoctorEleks;encrypt=true");
        assertThat(MedicationSqlServerConnection.validate(noTrustFlag::get).url())
                .contains("databaseName=DoctorEleks");
    }

    @Test
    void refusesMissingOrBlankVariablesBeforeOpeningPool() {
        for (String key : CONFIG.keySet()) {
            var config = new HashMap<>(CONFIG);
            config.remove(key);
            reject(config, key);
            config.put(key, "  ");
            reject(config, key);
        }
    }

    @Test
    void refusesMalformedUrlCredentialsAndUnknownPropertiesWithoutEchoingValues() {
        var config = new HashMap<>(CONFIG);
        for (String invalid : List.of(
                "jdbc:postgresql://127.0.0.1:11433/LLPLab",
                "jdbc:sqlserver://127.0.0.1:11433;databaseName=LLPLab;encrypt=true;trustServerCertificate=true;",
                "jdbc:sqlserver://:11433;databaseName=LLPLab;encrypt=true",
                "jdbc:sqlserver://llp_test:synthetic-canary@127.0.0.1:11433;databaseName=LLPLab;encrypt=true",
                "jdbc:sqlserver://host with space:11433;databaseName=LLPLab;encrypt=true",
                "jdbc:sqlserver://host\\instance:11433;databaseName=LLPLab;encrypt=true",
                "jdbc:sqlserver://127.0.0.1:99999;databaseName=LLPLab;encrypt=true",
                "jdbc:sqlserver://127.0.0.1:0;databaseName=LLPLab;encrypt=true",
                URL.replace("databaseName=LLPLab", "databaseName="),
                URL.replace("encrypt=true;", ""),
                URL.replace("encrypt=true", "encrypt=false"),
                URL.replace("trustServerCertificate=true", "trustServerCertificate=maybe"),
                URL.replace("databaseName=LLPLab", "databaseName=LLPLab;databaseName=synthetic-canary"),
                URL + ";failoverPartner=synthetic-canary",
                URL + ";user=synthetic-canary",
                URL + ";password=synthetic-canary",
                URL + ";integratedSecurity=true",
                URL + ";unknownProperty=synthetic-canary")) {
            config.put("APP_MIS_DB_URL", invalid);
            reject(config, "APP_MIS_DB_URL");
        }
    }

    private static void reject(Map<String, String> values, String key) {
        assertThatThrownBy(() -> MedicationSqlServerConnection.validate(values::get))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(key)
                .hasMessageNotContaining("synthetic-canary").hasNoCause();
        assertThatThrownBy(() -> MedicationSqlServerConnection.open(values::get))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(key)
                .hasMessageNotContaining("synthetic-canary").hasNoCause();
    }
}
