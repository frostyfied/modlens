package com.modlens.core.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MetricSampleTest {

    @Test
    @DisplayName("Should create valid MetricSample with current timestamp")
    void shouldCreateValidSample() {
        MetricSample sample = MetricSample.now(MetricType.FPS, 60.0);

        assertNotNull(sample);
        assertEquals(MetricType.FPS, sample.type());
        assertEquals(60.0, sample.value());
        assertTrue(sample.timestampEpochMs() > 0);
    }

    @Test
    @DisplayName("Should reject null metric type")
    void shouldRejectNullType() {
        assertThrows(NullPointerException.class, () -> new MetricSample(null, 10.0, 1000L));
    }

    @Test
    @DisplayName("Should reject NaN and infinite values")
    void shouldRejectNonFiniteValues() {
        assertThrows(IllegalArgumentException.class, () -> new MetricSample(MetricType.FPS, Double.NaN, 1000L));
        assertThrows(IllegalArgumentException.class, () -> new MetricSample(MetricType.FPS, Double.POSITIVE_INFINITY, 1000L));
        assertThrows(IllegalArgumentException.class, () -> new MetricSample(MetricType.FPS, Double.NEGATIVE_INFINITY, 1000L));
    }

    @Test
    @DisplayName("Should reject negative timestamp")
    void shouldRejectNegativeTimestamp() {
        assertThrows(IllegalArgumentException.class, () -> new MetricSample(MetricType.FPS, 60.0, -1L));
    }
}
