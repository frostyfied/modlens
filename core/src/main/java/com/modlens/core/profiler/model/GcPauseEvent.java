package com.modlens.core.profiler.model;

import java.util.Objects;

/**
 * Summary record of a Garbage Collection pause captured during profiling.
 *
 * @param timestampEpochMs event timestamp in epoch milliseconds
 * @param durationMs       stop-the-world pause duration in milliseconds
 * @param gcName           garbage collector name (e.g. "G1 Young Generation")
 * @param cause            GC trigger cause (e.g. "G1 Evacuation Pause")
 */
public record GcPauseEvent(
        long timestampEpochMs,
        double durationMs,
        String gcName,
        String cause
) {
    public GcPauseEvent {
        Objects.requireNonNull(gcName, "gcName cannot be null");
        if (cause == null) cause = "Unknown";
    }
}
