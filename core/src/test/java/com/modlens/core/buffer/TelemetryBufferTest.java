package com.modlens.core.buffer;

import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TelemetryBufferTest {

    @Test
    @DisplayName("Should enqueue samples up to capacity and drain them")
    void shouldQueueAndDrainSamples() {
        TelemetryBuffer buffer = new TelemetryBuffer(10);
        buffer.offer(MetricSample.now(MetricType.FPS, 60.0));
        buffer.offer(MetricSample.now(MetricType.TICK_TIME_MS, 15.0));

        assertEquals(2, buffer.size());
        assertEquals(0, buffer.droppedCount());

        List<MetricSample> drained = buffer.drainAll();
        assertEquals(2, drained.size());
        assertEquals(0, buffer.size());
        assertTrue(buffer.isEmpty());
    }

    @Test
    @DisplayName("Should discard oldest samples when capacity is exceeded without blocking")
    void shouldDiscardOldestOnOverflow() {
        TelemetryBuffer buffer = new TelemetryBuffer(3);

        buffer.offer(new MetricSample(MetricType.FPS, 10.0, 1000L));
        buffer.offer(new MetricSample(MetricType.FPS, 20.0, 2000L));
        buffer.offer(new MetricSample(MetricType.FPS, 30.0, 3000L));
        assertEquals(3, buffer.size());
        assertEquals(0, buffer.droppedCount());

        // Exceed capacity
        buffer.offer(new MetricSample(MetricType.FPS, 40.0, 4000L));
        assertEquals(3, buffer.size());
        assertEquals(1, buffer.droppedCount());

        List<MetricSample> drained = buffer.drainAll();
        assertEquals(3, drained.size());
        // Sample with value 10.0 should have been discarded
        assertEquals(20.0, drained.get(0).value());
        assertEquals(30.0, drained.get(1).value());
        assertEquals(40.0, drained.get(2).value());
    }

    @Test
    @DisplayName("Should reject invalid capacity")
    void shouldRejectInvalidCapacity() {
        assertThrows(IllegalArgumentException.class, () -> new TelemetryBuffer(0));
        assertThrows(IllegalArgumentException.class, () -> new TelemetryBuffer(-5));
    }
}
