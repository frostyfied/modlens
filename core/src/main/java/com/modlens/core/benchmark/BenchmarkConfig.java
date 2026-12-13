package com.modlens.core.benchmark;

import java.util.Objects;
import java.util.UUID;

/**
 * Configuration parameters for a benchmark run.
 */
public record BenchmarkConfig(
        String benchmarkId,
        String testName,
        BenchmarkScenario scenario,
        int warmupDurationSec,
        int testDurationSec,
        double flightDistanceBlocks,
        boolean pregenerateChunks,
        Double customAnchorX,
        Double customAnchorY,
        Double customAnchorZ,
        Float customAnchorYaw,
        Float customAnchorPitch
) {
    public BenchmarkConfig {
        if (benchmarkId == null || benchmarkId.isBlank()) {
            benchmarkId = UUID.randomUUID().toString().substring(0, 8);
        }
        Objects.requireNonNull(scenario, "scenario");
        testName = testName == null || testName.isBlank() ? scenario.getDisplayName() : testName;
        warmupDurationSec = Math.max(0, Math.min(warmupDurationSec, 600));
        testDurationSec = Math.max(5, Math.min(testDurationSec, 600));
        if (!Double.isFinite(flightDistanceBlocks) || flightDistanceBlocks <= 0) {
            flightDistanceBlocks = 300.0;
        }
        flightDistanceBlocks = Math.min(8192, flightDistanceBlocks);
    }

    public BenchmarkConfig(
            String benchmarkId,
            String testName,
            BenchmarkScenario scenario,
            int warmupDurationSec,
            int testDurationSec,
            double flightDistanceBlocks,
            boolean pregenerateChunks
    ) {
        this(benchmarkId, testName, scenario, warmupDurationSec, testDurationSec, flightDistanceBlocks, pregenerateChunks, null, null, null, null, null);
    }

    public BenchmarkConfig(
            String benchmarkId,
            String testName,
            BenchmarkScenario scenario,
            int warmupDurationSec,
            int testDurationSec,
            double flightDistanceBlocks
    ) {
        this(benchmarkId, testName, scenario, warmupDurationSec, testDurationSec, flightDistanceBlocks, false, null, null, null, null, null);
    }

    public static BenchmarkConfig createDefault(BenchmarkScenario scenario) {
        return switch (scenario) {
            case IDLE_STATIONARY -> new BenchmarkConfig(null, "Idle Baseline (30s)", scenario, 5, 30, 0, false);
            case FLIGHT_WAYPOINT -> new BenchmarkConfig(null, "Waypoint Flight (30s)", scenario, 5, 30, 400.0, true);
            case WORLD_GEN_STRESS -> new BenchmarkConfig(null, "World-Gen Stress (45s)", scenario, 5, 45, 0, false);
            case MANUAL_FREEPLAY -> new BenchmarkConfig(null, "Custom Gameplay (30s)", scenario, 5, 30, 0, false);
        };
    }
}
