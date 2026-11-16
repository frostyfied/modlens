package com.modlens.core.startup;

import java.util.Objects;

/**
 * Measured duration of a single startup phase.
 *
 * @param phase         the startup phase
 * @param startEpochMs  start timestamp
 * @param endEpochMs    end timestamp
 * @param durationMs    phase duration in milliseconds
 */
public record StartupPhaseTiming(
        StartupPhase phase,
        long startEpochMs,
        long endEpochMs,
        long durationMs
) {
    public StartupPhaseTiming {
        Objects.requireNonNull(phase, "phase cannot be null");
        if (durationMs < 0) {
            durationMs = Math.max(0, endEpochMs - startEpochMs);
        }
    }
}
