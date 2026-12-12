package com.superhumans.equipment;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Registers equipment controllers only when the shared provenance decision is
 * ON. The condition evaluates the same cached decision as
 * {@link EquipmentFeatureGate}, so route registration, permissions, reads and
 * migrations cannot diverge.
 */
public class EquipmentEnabledCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        return EquipmentProvenance.current().enabled();
    }
}