package com.superhumans.equipment;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Single Spring-visible decision for the equipment module. All conditional
 * routes, permission catalog entries, personal access queries, database reads
 * and Liquibase wiring must use this gate; no role, including ADMINISTRATOR,
 * can bypass it.
 */
@Slf4j
@Component
public class EquipmentFeatureGate {

    private final EquipmentProvenance.Decision decision;

    public EquipmentFeatureGate() {
        this(EquipmentProvenance.current());
        log.info("Equipment feature provenance: enabled={} branch={} sha={} reason={}",
                decision.enabled(), decision.branch(), decision.sha(), decision.reason());
    }

    public EquipmentFeatureGate(EquipmentProvenance.Decision decision) {
        this.decision = decision;
    }

    public boolean enabled() {
        return decision.enabled();
    }

    public String buildSha() {
        return decision.sha();
    }

    public String reason() {
        return decision.reason();
    }
}