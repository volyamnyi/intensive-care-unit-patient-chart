package com.superhumans.shifthandover.service;

import java.util.UUID;

/**
 * Server-only source adapter. Must verify scope, required cards, versions and
 * freshness and the actual accepting actor's required card reviews; unavailable
 * sources never mean an empty clinical handover. Manual fallback must be
 * explicitly attested, version-bound and acknowledged, never a success no-op.
 */
@FunctionalInterface
public interface HandoverSourceGuard {
    void verify(UUID handoverId, int revision, String operation, long actorId);
}
