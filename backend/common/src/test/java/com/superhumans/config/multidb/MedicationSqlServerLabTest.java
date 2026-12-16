package com.superhumans.config.multidb;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MedicationSqlServerLabTest {
    private static final Map<String, String> CONFIG = Map.of(
            "APP_MIS_DB_URL", MedicationSqlServerLab.URL,
            "APP_MIS_DB_USERNAME", "llp_test",
            "APP_MIS_DB_PASSWORD", "synthetic-canary");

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
    void refusesOtherDestinationsPropertiesAndPrincipalsWithoutEchoingSecrets() {
        var config = new HashMap<>(CONFIG);
        String url = MedicationSqlServerLab.URL;
        for (String invalid : java.util.List.of(
                url.replace("127.0.0.1", "synthetic-canary.invalid"),
                url.replace("LLPLab", "synthetic-canary"),
                url.replace("encrypt=true;", ""),
                url.replace("encrypt=true", "encrypt=false"),
                url + ";encrypt=true", url + ";failoverPartner=synthetic-canary",
                url + ";user=synthetic-canary", url + ";password=synthetic-canary")) {
            config.put("APP_MIS_DB_URL", invalid);
            reject(config, "APP_MIS_DB_URL");
        }
        config.put("APP_MIS_DB_URL", MedicationSqlServerLab.URL);
        config.put("APP_MIS_DB_USERNAME", "synthetic-canary");
        reject(config, "APP_MIS_DB_USERNAME");
    }

    private static void reject(Map<String, String> values, String key) {
        assertThatThrownBy(() -> MedicationSqlServerLab.open(values::get))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(key)
                .hasMessageNotContaining("synthetic-canary").hasNoCause();
    }
}
