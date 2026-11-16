package com.modlens.core.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TelemetryBatchTest {

    @Test
    @DisplayName("Should create immutable batch with sample copies")
    void shouldCreateImmutableBatch() {
        EnvironmentInfo env = EnvironmentInfo.createCurrent("1.21.1", "NeoForge", "21.1.266", "0.1.0");
        List<MetricSample> samples = new ArrayList<>();
        samples.add(MetricSample.now(MetricType.FPS, 60.0));

        TelemetryBatch batch = new TelemetryBatch("session-123", System.currentTimeMillis(), env, samples);

        assertEquals(1, batch.samples().size());
        assertEquals("session-123", batch.sessionId());

        // Modifying original list must not affect batch
        samples.add(MetricSample.now(MetricType.TICK_TIME_MS, 12.5));
        assertEquals(1, batch.samples().size());

        // Batch samples list should be unmodifiable
        assertThrows(UnsupportedOperationException.class, () -> batch.samples().add(MetricSample.now(MetricType.FPS, 30.0)));
    }
}
