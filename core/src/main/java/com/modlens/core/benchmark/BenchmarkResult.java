package com.modlens.core.benchmark;

import java.util.Collections;
import java.util.List;

/**
 * Complete statistical report of a finished benchmark run.
 */
public record BenchmarkResult(
        String benchmarkId,
        String testName,
        BenchmarkScenario scenario,
        long startedEpochMs,
        long durationMs,
        int serverTickCount,
        int renderFrameCount,

        // FPS metrics
        double avgFps,
        double minFps,
        double maxFps,
        double p5Fps,
        double p1LowFps,
        double p01LowFps,

        // Server tick metrics
        double avgMspt,
        double p50Mspt,
        double p95Mspt,
        double p99Mspt,
        double maxMspt,

        // Memory & GC
        long peakHeapBytes,
        long avgHeapBytes,

        // Chunks
        int generatedChunks,
        int loadedChunks,

        // Environment metadata
        String worldSeed,
        String dimension,
        String startCoordinates,
        int modCount,
        List<String> installedModIds,
        RunEvidence evidence
) {
    /** Compatibility constructor for summary-only records. */
    public BenchmarkResult(String benchmarkId, String testName, BenchmarkScenario scenario, long startedEpochMs,
                           long durationMs, int serverTickCount, int renderFrameCount, double avgFps,
                           double minFps, double maxFps, double p5Fps, double p1LowFps, double p01LowFps,
                           double avgMspt, double p50Mspt, double p95Mspt, double p99Mspt, double maxMspt,
                           long peakHeapBytes, long avgHeapBytes, int generatedChunks, int loadedChunks,
                           String worldSeed, String dimension, String startCoordinates, int modCount,
                           List<String> installedModIds) {
        this(benchmarkId, testName, scenario, startedEpochMs, durationMs, serverTickCount, renderFrameCount,
                avgFps, minFps, maxFps, p5Fps, p1LowFps, p01LowFps, avgMspt, p50Mspt, p95Mspt, p99Mspt,
                maxMspt, peakHeapBytes, avgHeapBytes, generatedChunks, loadedChunks, worldSeed, dimension,
                startCoordinates, modCount, installedModIds, null);
    }

    public BenchmarkResult {
        installedModIds = installedModIds == null ? Collections.emptyList() : List.copyOf(installedModIds);
    }

    /**
     * Calculates percentiles and 1% lows from raw frame-times / tick-times.
     */
    public static double calculatePercentile(List<Double> sortedValues, double percentile) {
        if (sortedValues == null || sortedValues.isEmpty()) return 0.0;
        if (percentile <= 0.0) return sortedValues.get(0);
        if (percentile >= 100.0) return sortedValues.get(sortedValues.size() - 1);

        double index = (percentile / 100.0) * (sortedValues.size() - 1);
        int lower = (int) Math.floor(index);
        int upper = (int) Math.ceil(index);
        if (lower == upper) return sortedValues.get(lower);

        double fraction = index - lower;
        return sortedValues.get(lower) + fraction * (sortedValues.get(upper) - sortedValues.get(lower));
    }
}
