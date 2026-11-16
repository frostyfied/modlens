package com.modlens.core.benchmark;

/**
 * Progress payload broadcast to desktop clients during benchmark execution.
 */
public record BenchmarkProgressPayload(
        String benchmarkId,
        BenchmarkState state,
        int elapsedSec,
        int totalSec,
        double progressPercentage,
        double currentFps,
        double currentMspt
) {
    public enum BenchmarkState {
        WARMING_UP,
        MEASURING,
        COMPLETED,
        CANCELLED
    }
}
