package com.modlens.core.benchmark;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BenchmarkComparisonTest {

    @Test
    void actualFramesRetainHitchesAndWeightLongFramesByTime() {
        var intervals = new java.util.ArrayList<>(java.util.Collections.nCopies(99, 10.0));
        intervals.add(100.0);
        var measured = FrameStatistics.from(intervals);
        assertEquals(100000.0 / 1090, measured.avgFps(), 0.001);
        assertEquals(10, measured.low1());
        assertEquals(0, measured.low01());
        assertEquals(1, measured.hitches());
        assertEquals(10, measured.p50());
    }

    @Test
    void testPercentileCalculations() {
        List<Double> values = new ArrayList<>();
        for (double i = 1.0; i <= 100.0; i++) {
            values.add(i);
        }
        Collections.sort(values);

        assertEquals(1.0, BenchmarkResult.calculatePercentile(values, 0.0), 0.001);
        assertEquals(50.5, BenchmarkResult.calculatePercentile(values, 50.0), 0.001);
        assertEquals(95.05, BenchmarkResult.calculatePercentile(values, 95.0), 0.001);
        assertEquals(99.01, BenchmarkResult.calculatePercentile(values, 99.0), 0.001);
        assertEquals(100.0, BenchmarkResult.calculatePercentile(values, 100.0), 0.001);
    }

    @Test
    void testSignificantImprovementComparison() {
        BenchmarkResult baseline = new BenchmarkResult(
                "run-1", "Baseline", BenchmarkScenario.FLIGHT_WAYPOINT,
                1000L, 30000L, 600, 1800,
                60.0, 30.0, 75.0, 45.0, 35.0, 25.0,
                35.0, 32.0, 48.0, 55.0, 62.0,
                2000L * 1024 * 1024, 1500L * 1024 * 1024,
                0, 450,
                "123456", "minecraft:overworld", "0, 80, 0", 120, List.of("mod_a")
        );

        // Target has +25% FPS (75 FPS) and lower MSPT (25ms vs 35ms)
        BenchmarkResult target = new BenchmarkResult(
                "run-2", "Optimized", BenchmarkScenario.FLIGHT_WAYPOINT,
                40000L, 30000L, 600, 2250,
                75.0, 45.0, 90.0, 60.0, 50.0, 40.0,
                25.0, 23.0, 35.0, 40.0, 45.0,
                1800L * 1024 * 1024, 1400L * 1024 * 1024,
                0, 450,
                "123456", "minecraft:overworld", "0, 80, 0", 120, List.of("mod_a")
        );

        BenchmarkComparison comparison = BenchmarkComparison.compare(baseline, target);

        assertTrue(comparison.isDirectlyComparable());
        assertEquals(15.0, comparison.fpsDelta(), 0.01);
        assertEquals(25.0, comparison.fpsPercentDelta(), 0.01);
        assertEquals(15.0, comparison.p1LowDelta(), 0.01);
        assertEquals(-10.0, comparison.msptDelta(), 0.01);
        assertEquals(BenchmarkComparison.ComparisonVerdict.SIGNIFICANT_IMPROVEMENT, comparison.verdict());
        assertTrue(comparison.caveats().isEmpty());
        BenchmarkResult conflicting = new BenchmarkResult("mixed", "mixed", target.scenario(),
                0, target.durationMs(), 600, 2200, 75, 40, 90, 45, 35, 25,
                49, 40, 77, 81, 95, 500, 400, 0, 40,
                target.worldSeed(), target.dimension(), target.startCoordinates(), 120, target.installedModIds());
        assertEquals(BenchmarkComparison.ComparisonVerdict.MIXED, BenchmarkComparison.compare(baseline, conflicting).verdict());

    }

    @Test
    void testIncompatibleScenarioComparisonProducesCaveat() {
        BenchmarkResult runIdle = new BenchmarkResult(
                "run-1", "Idle Test", BenchmarkScenario.IDLE_STATIONARY,
                1000L, 30000L, 600, 3000,
                100.0, 80.0, 120.0, 90.0, 85.0, 75.0,
                18.0, 16.0, 22.0, 25.0, 28.0,
                1000L, 800L, 0, 100,
                "seed1", "minecraft:overworld", "0, 70, 0", 50, List.of()
        );

        BenchmarkResult runFlight = new BenchmarkResult(
                "run-2", "Flight Test", BenchmarkScenario.FLIGHT_WAYPOINT,
                40000L, 30000L, 600, 1500,
                50.0, 30.0, 70.0, 40.0, 35.0, 25.0,
                38.0, 35.0, 52.0, 60.0, 65.0,
                1500L, 1200L, 0, 400,
                "seed1", "minecraft:overworld", "0, 70, 0", 50, List.of()
        );

        BenchmarkComparison comparison = BenchmarkComparison.compare(runIdle, runFlight);

        assertFalse(comparison.isDirectlyComparable());
        assertFalse(comparison.caveats().isEmpty());
        assertTrue(comparison.caveats().get(0).contains("Scenarios differ"));
    }

    @Test
    void testDifferentAnchorLocationsProducesCaveat() {
        BenchmarkResult run1 = new BenchmarkResult(
                "run-1", "Anchor A", BenchmarkScenario.FLIGHT_WAYPOINT,
                1000L, 30000L, 600, 1800,
                60.0, 30.0, 75.0, 45.0, 35.0, 25.0,
                35.0, 32.0, 48.0, 55.0, 62.0,
                1000L, 800L, 0, 100,
                "seed1", "minecraft:overworld", "0, 100, 0", 10, List.of()
        );

        BenchmarkResult run2 = new BenchmarkResult(
                "run-2", "Anchor B", BenchmarkScenario.FLIGHT_WAYPOINT,
                40000L, 30000L, 600, 1800,
                62.0, 31.0, 76.0, 46.0, 36.0, 26.0,
                34.0, 31.0, 47.0, 54.0, 61.0,
                1000L, 800L, 0, 100,
                "seed1", "minecraft:overworld", "500, 100, 500", 10, List.of()
        );

        BenchmarkComparison comparison = BenchmarkComparison.compare(run1, run2);

        assertFalse(comparison.isDirectlyComparable());
        assertTrue(comparison.caveats().stream().anyMatch(c -> c.contains("Start coordinates differ")));
    }
}
