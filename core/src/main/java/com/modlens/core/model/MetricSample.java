package com.modlens.core.model;

import java.util.Objects;

/**
 * An immutable point-in-time performance metric sample.
 *
 * @param type               the metric type
 * @param value              the sampled numerical value (must be finite)
 * @param timestampEpochMs   the millisecond epoch timestamp when sample was recorded
 */
public record MetricSample(MetricType type, double value, long timestampEpochMs) {

    public MetricSample {
        Objects.requireNonNull(type, "MetricType cannot be null");
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Metric value must be finite, got: " + value);
        }
        if (timestampEpochMs < 0) {
            throw new IllegalArgumentException("Timestamp must be non-negative, got: " + timestampEpochMs);
        }
    }

    public static MetricSample now(MetricType type, double value) {
        return new MetricSample(type, value, System.currentTimeMillis());
    }
}
