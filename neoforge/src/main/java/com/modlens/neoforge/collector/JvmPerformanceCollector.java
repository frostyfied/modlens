package com.modlens.neoforge.collector;

import com.modlens.core.buffer.TelemetryBuffer;
import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;

import java.util.Objects;

/**
 * Lightweight collector for JVM memory occupancy.
 */
public class JvmPerformanceCollector {

    private final TelemetryBuffer buffer;

    public JvmPerformanceCollector(TelemetryBuffer buffer) {
        this.buffer = Objects.requireNonNull(buffer, "buffer cannot be null");
    }

    public void collect() {
        Runtime runtime = Runtime.getRuntime();
        long total = runtime.totalMemory();
        long free = runtime.freeMemory();
        long used = total - free;
        long max = runtime.maxMemory();

        buffer.offer(MetricSample.now(MetricType.HEAP_USED_BYTES, used));
        buffer.offer(MetricSample.now(MetricType.HEAP_MAX_BYTES, max));
    }
}
