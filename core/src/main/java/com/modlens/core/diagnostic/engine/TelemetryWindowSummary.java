package com.modlens.core.diagnostic.engine;

import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Aggregated summary statistics computed across a window of telemetry samples.
 * Provides statistical percentiles and averages for deterministic rule evaluation.
 */
public record TelemetryWindowSummary(
        int tickSampleCount,
        double avgMspt,
        double minMspt,
        double maxMspt,
        double p95Mspt,
        double p99Mspt,

        int fpsSampleCount,
        double avgFps,
        double minFps,
        double maxFps,
        double p5Fps,

        long avgHeapUsedBytes,
        long maxHeapUsedBytes,
        long latestHeapMaxBytes,
        double heapUtilizationPercent,

        int latestLoadedChunks,
        int latestEntityCount,
        int generatedChunkCount,
        int loadedFromStorageChunkCount,
        int savedChunkCount,
        int maxPendingTasks,
        int latestPendingTasks,
        long windowStartEpochMs,
        long windowEndEpochMs
) {
    public static final TelemetryWindowSummary EMPTY = new TelemetryWindowSummary(
            0, 0, 0, 0, 0, 0,
            0, 0, 0, 0, 0,
            0, 0, 0, 0,
            0, 0, 0, 0, 0, 0, 0, 0, 0
    );

    /**
     * Computes summary metrics from a collection of raw telemetry samples.
     */
    public static TelemetryWindowSummary fromSamples(Collection<MetricSample> samples) {
        if (samples == null || samples.isEmpty()) {
            return EMPTY;
        }

        List<Double> tickTimes = new ArrayList<>();
        List<Double> fpsValues = new ArrayList<>();
        List<Double> heapUsedValues = new ArrayList<>();
        long maxHeap = 0;
        int chunks = 0;
        int entities = 0;
        int genChunks = 0;
        int diskLoadedChunks = 0;
        int savedChunks = 0;
        int maxTasks = 0;
        int latestTasks = 0;
        long startMs = Long.MAX_VALUE;
        long endMs = Long.MIN_VALUE;

        for (MetricSample s : samples) {
            long ts = s.timestampEpochMs();
            if (ts < startMs) startMs = ts;
            if (ts > endMs) endMs = ts;

            if (s.type() == MetricType.TICK_TIME_MS) {
                tickTimes.add(s.value());
            } else if (s.type() == MetricType.FPS) {
                fpsValues.add(s.value());
            } else if (s.type() == MetricType.HEAP_USED_BYTES) {
                heapUsedValues.add(s.value());
            } else if (s.type() == MetricType.HEAP_MAX_BYTES) {
                maxHeap = (long) s.value();
            } else if (s.type() == MetricType.LOADED_CHUNKS) {
                chunks = (int) s.value();
            } else if (s.type() == MetricType.ENTITY_COUNT) {
                entities = (int) s.value();
            } else if (s.type() == MetricType.CHUNK_GEN_COUNT) {
                genChunks += (int) s.value();
            } else if (s.type() == MetricType.CHUNK_LOAD_COUNT) {
                diskLoadedChunks += (int) s.value();
            } else if (s.type() == MetricType.CHUNK_SAVE_COUNT) {
                savedChunks += (int) s.value();
            } else if (s.type() == MetricType.CHUNK_PENDING_TASKS) {
                int tasks = (int) s.value();
                latestTasks = tasks;
                if (tasks > maxTasks) maxTasks = tasks;
            }
        }

        if (startMs == Long.MAX_VALUE) startMs = 0;
        if (endMs == Long.MIN_VALUE) endMs = 0;

        // Tick calculations
        double avgMspt = 0, minMspt = 0, maxMspt = 0, p95Mspt = 0, p99Mspt = 0;
        if (!tickTimes.isEmpty()) {
            Collections.sort(tickTimes);
            double sum = 0;
            for (double v : tickTimes) sum += v;
            avgMspt = sum / tickTimes.size();
            minMspt = tickTimes.get(0);
            maxMspt = tickTimes.get(tickTimes.size() - 1);
            p95Mspt = percentile(tickTimes, 0.95);
            p99Mspt = percentile(tickTimes, 0.99);
        }

        // FPS calculations
        double avgFps = 0, minFps = 0, maxFps = 0, p5Fps = 0;
        if (!fpsValues.isEmpty()) {
            Collections.sort(fpsValues);
            double sum = 0;
            for (double v : fpsValues) sum += v;
            avgFps = sum / fpsValues.size();
            minFps = fpsValues.get(0);
            maxFps = fpsValues.get(fpsValues.size() - 1);
            p5Fps = percentile(fpsValues, 0.05); // 5th percentile = frame drop threshold
        }

        // Heap calculations
        long avgHeap = 0, peakHeap = 0;
        double utilPct = 0;
        if (!heapUsedValues.isEmpty()) {
            double sum = 0;
            for (double v : heapUsedValues) {
                sum += v;
                if ((long) v > peakHeap) peakHeap = (long) v;
            }
            avgHeap = (long) (sum / heapUsedValues.size());
            if (maxHeap > 0) {
                utilPct = (avgHeap / (double) maxHeap) * 100.0;
            }
        }

        return new TelemetryWindowSummary(
                tickTimes.size(), avgMspt, minMspt, maxMspt, p95Mspt, p99Mspt,
                fpsValues.size(), avgFps, minFps, maxFps, p5Fps,
                avgHeap, peakHeap, maxHeap, utilPct,
                chunks, entities,
                genChunks, diskLoadedChunks, savedChunks, maxTasks, latestTasks,
                startMs, endMs
        );
    }

    private static double percentile(List<Double> sortedList, double p) {
        if (sortedList.isEmpty()) return 0.0;
        if (sortedList.size() == 1) return sortedList.get(0);
        int index = (int) Math.ceil(p * sortedList.size()) - 1;
        if (index < 0) index = 0;
        if (index >= sortedList.size()) index = sortedList.size() - 1;
        return sortedList.get(index);
    }
}
