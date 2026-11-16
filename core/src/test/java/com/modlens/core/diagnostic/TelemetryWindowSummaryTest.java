package com.modlens.core.diagnostic;

import com.modlens.core.diagnostic.engine.TelemetryWindowSummary;
import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TelemetryWindowSummaryTest {

    @Test
    void testEmptySamplesProducesEmptySummary() {
        TelemetryWindowSummary summary = TelemetryWindowSummary.fromSamples(List.of());
        assertEquals(0, summary.tickSampleCount());
        assertEquals(0.0, summary.avgMspt());
        assertEquals(0, summary.fpsSampleCount());
        assertEquals(0.0, summary.avgFps());
        assertEquals(0, summary.latestHeapMaxBytes());
    }

    @Test
    void testCalculationsFromSamples() {
        List<MetricSample> samples = new ArrayList<>();
        long now = 100000L;

        // 10 tick samples: 40, 42, 45, 48, 50, 52, 55, 60, 70, 90
        double[] msptValues = {40.0, 42.0, 45.0, 48.0, 50.0, 52.0, 55.0, 60.0, 70.0, 90.0};
        for (double v : msptValues) {
            samples.add(new MetricSample(MetricType.TICK_TIME_MS, v, now++));
        }

        // 5 FPS samples: 30, 45, 55, 60, 60
        double[] fpsValues = {30.0, 45.0, 55.0, 60.0, 60.0};
        for (double v : fpsValues) {
            samples.add(new MetricSample(MetricType.FPS, v, now++));
        }

        // Heap samples: 2GB max, 1.5GB used
        long maxBytes = 2L * 1024 * 1024 * 1024;
        long usedBytes = (long) (1.5 * 1024 * 1024 * 1024);
        samples.add(new MetricSample(MetricType.HEAP_MAX_BYTES, maxBytes, now++));
        samples.add(new MetricSample(MetricType.HEAP_USED_BYTES, usedBytes, now++));

        // Chunk samples
        samples.add(new MetricSample(MetricType.CHUNK_GEN_COUNT, 12, now++));
        samples.add(new MetricSample(MetricType.CHUNK_LOAD_COUNT, 45, now++));
        samples.add(new MetricSample(MetricType.CHUNK_SAVE_COUNT, 8, now++));
        samples.add(new MetricSample(MetricType.CHUNK_PENDING_TASKS, 25, now++));

        TelemetryWindowSummary summary = TelemetryWindowSummary.fromSamples(samples);

        assertEquals(10, summary.tickSampleCount());
        assertEquals(55.2, summary.avgMspt(), 0.01);
        assertEquals(40.0, summary.minMspt());
        assertEquals(90.0, summary.maxMspt());
        assertTrue(summary.p95Mspt() >= 70.0);

        assertEquals(5, summary.fpsSampleCount());
        assertEquals(50.0, summary.avgFps(), 0.01);
        assertEquals(30.0, summary.minFps());
        assertEquals(60.0, summary.maxFps());

        assertEquals(maxBytes, summary.latestHeapMaxBytes());
        assertEquals(usedBytes, summary.avgHeapUsedBytes());
        assertEquals(75.0, summary.heapUtilizationPercent(), 0.1);

        assertEquals(12, summary.generatedChunkCount());
        assertEquals(45, summary.loadedFromStorageChunkCount());
        assertEquals(8, summary.savedChunkCount());
        assertEquals(25, summary.maxPendingTasks());
        assertEquals(25, summary.latestPendingTasks());
    }
}
