package com.superhumans.shifthandover.service;

import java.util.UUID;

/**
 * Server-only source adapter. Must verify scope, required cards, versions and
 * freshness and the actual accepting actor's required card reviews; unavailable
 * sources never mean an empty clinical handover. Initial core supports only
 * certified empty handovers; patient-card support must not be enabled without reviews.
 */
@FunctionalInterface
public interface HandoverSourceGuard {
    void verify(UUID handoverId, int revision, String operation, long actorId);
}
