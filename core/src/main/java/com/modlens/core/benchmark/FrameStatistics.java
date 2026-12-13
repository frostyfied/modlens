package com.modlens.core.benchmark;

import java.util.List;

/** Durations are measured between render completions and expressed in milliseconds. */
public record FrameStatistics(double avgFps, double minFps, double maxFps, double p5Fps,
                              double low1, double low01, double p50, double p95, double p99, long hitches) {
    public static FrameStatistics from(List<Double> intervals) {
        var sorted = intervals.stream().sorted().toList();
        double p95 = BenchmarkResult.calculatePercentile(sorted, 95);
        return new FrameStatistics(fps(sorted.stream().mapToDouble(Double::doubleValue).average().orElse(0)),
                fps(BenchmarkResult.calculatePercentile(sorted, 100)), fps(BenchmarkResult.calculatePercentile(sorted, 0)),
                fps(p95), low(sorted, 100), low(sorted, 1000), BenchmarkResult.calculatePercentile(sorted, 50),
                p95, BenchmarkResult.calculatePercentile(sorted, 99), intervals.stream().filter(ms -> ms > 50).count());
    }

    private static double fps(double ms) { return ms > 0 ? 1000 / ms : 0; }

    private static double low(List<Double> sorted, int denominator) {
        if (sorted.size() < denominator) return 0;
        int count = (int) ((sorted.size() + (long) denominator - 1) / denominator);
        return fps(sorted.subList(sorted.size() - count, sorted.size()).stream()
                .mapToDouble(Double::doubleValue).average().orElseThrow());
    }
}
