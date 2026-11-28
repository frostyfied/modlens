package com.modlens.core.profiler.model;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Complete performance profiling report generated from a JFR recording session.
 *
 * @param recordingId           unique recording identifier
 * @param recordingName         user-friendly session title
 * @param startedAtEpochMs      session start epoch
 * @param stoppedAtEpochMs      session end epoch
 * @param durationMs            total recording duration in milliseconds
 * @param totalExecutionSamples total number of CPU stack samples gathered
 * @param topHotspots           ranked list of highest-frequency method hotspots
 * @param gcPauses              all GC pause events captured during recording
 * @param totalGcPauseMs        cumulative GC pause duration in milliseconds
 * @param samplesByMod          aggregated sample counts grouped by attributed mod ID
 */
public record ProfilingReport(
        String recordingId,
        String recordingName,
        long startedAtEpochMs,
        long stoppedAtEpochMs,
        long durationMs,
        long totalExecutionSamples,
        List<ExecutionHotspot> topHotspots,
        List<GcPauseEvent> gcPauses,
        double totalGcPauseMs,
        Map<String, Long> samplesByMod,
        List<StackBucket> stacks
) {
    public record StackBucket(long epochSecond, String thread, String leafOwner, String nearestMod, long samples) {}

    public ProfilingReport(
        String recordingId,
        String recordingName,
        long startedAtEpochMs,
        long stoppedAtEpochMs,
        long durationMs,
        long totalExecutionSamples,
        List<ExecutionHotspot> topHotspots,
        List<GcPauseEvent> gcPauses,
        double totalGcPauseMs,
        Map<String, Long> samplesByMod) {
        this(recordingId, recordingName, startedAtEpochMs, stoppedAtEpochMs, durationMs,
                totalExecutionSamples, topHotspots, gcPauses, totalGcPauseMs, samplesByMod, List.of());
    }

    public ProfilingReport {
        stacks = stacks == null ? List.of() : List.copyOf(stacks);
        Objects.requireNonNull(recordingId, "recordingId cannot be null");
        Objects.requireNonNull(recordingName, "recordingName cannot be null");
        topHotspots = topHotspots == null ? Collections.emptyList() : List.copyOf(topHotspots);
        gcPauses = gcPauses == null ? Collections.emptyList() : List.copyOf(gcPauses);
        samplesByMod = samplesByMod == null ? Collections.emptyMap() : Map.copyOf(samplesByMod);
    }

    /**
     * Calculates the longest individual GC pause captured in this session.
     */
    public double longestGcPauseMs() {
        double max = 0.0;
        for (GcPauseEvent pause : gcPauses) {
            if (pause.durationMs() > max) {
                max = pause.durationMs();
            }
        }
        return max;
    }

    /**
     * Returns the percentage of CPU execution samples attributed to each mod.
     */
    public Map<String, Double> modPercentages() {
        if (totalExecutionSamples <= 0 || samplesByMod.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, Double> map = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, Long> entry : samplesByMod.entrySet()) {
            double pct = (entry.getValue() / (double) totalExecutionSamples) * 100.0;
            map.put(entry.getKey(), pct);
        }
        return map;
    }
}
