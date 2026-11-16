package com.modlens.core.model;

import java.util.List;
import java.util.Objects;

/**
 * A batch of collected metric samples transmitted from the game to the analyzer.
 *
 * @param sessionId              unique session UUID
 * @param batchTimestampEpochMs  timestamp when batch was packaged
 * @param environmentInfo        runtime environment metadata
 * @param samples                immutable list of metric samples
 */
public record TelemetryBatch(
        String sessionId,
        long batchTimestampEpochMs,
        EnvironmentInfo environmentInfo,
        List<MetricSample> samples
) {
    public TelemetryBatch {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        Objects.requireNonNull(environmentInfo, "environmentInfo cannot be null");
        Objects.requireNonNull(samples, "samples cannot be null");
        samples = List.copyOf(samples);
        if (sessionId.isBlank()) throw new IllegalArgumentException("sessionId cannot be blank");
        if (batchTimestampEpochMs < 0) throw new IllegalArgumentException("batchTimestamp must be non-negative");
    }
}
