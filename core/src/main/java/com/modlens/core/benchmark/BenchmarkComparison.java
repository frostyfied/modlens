package com.modlens.core.benchmark;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Comparative analysis between two benchmark runs (Run A: Baseline vs Run B: Target).
 */
public record BenchmarkComparison(
        BenchmarkResult baseline,
        BenchmarkResult target,
        double fpsDelta,
        double fpsPercentDelta,
        double p1LowDelta,
        double p1LowPercentDelta,
        double msptDelta,
        double msptPercentDelta,
        double p95MsptDelta,
        double peakHeapDeltaMb,
        ComparisonVerdict verdict,
        boolean isDirectlyComparable,
        List<String> caveats
) {
    public enum ComparisonVerdict {
        SIGNIFICANT_IMPROVEMENT("Significant Improvement", true),
        MODERATE_IMPROVEMENT("Moderate Improvement", true),
        NEGLIGIBLE_CHANGE("Negligible Difference (Within Normal Variance)", false),
        MODERATE_REGRESSION("Performance Regression Detected", false),
        SIGNIFICANT_REGRESSION("Significant Performance Regression", false);

        private final String label;
        private final boolean positive;

        ComparisonVerdict(String label, boolean positive) {
            this.label = label;
            this.positive = positive;
        }

        public String getLabel() {
            return label;
        }

        public boolean isPositive() {
            return positive;
        }
    }

    public static BenchmarkComparison compare(BenchmarkResult baseline, BenchmarkResult target) {
        Objects.requireNonNull(baseline, "baseline cannot be null");
        Objects.requireNonNull(target, "target cannot be null");

        double fpsDelta = target.avgFps() - baseline.avgFps();
        double fpsPct = baseline.avgFps() > 0 ? (fpsDelta / baseline.avgFps()) * 100.0 : 0.0;

        double p1LowDelta = target.p1LowFps() - baseline.p1LowFps();
        double p1LowPct = baseline.p1LowFps() > 0 ? (p1LowDelta / baseline.p1LowFps()) * 100.0 : 0.0;

        double msptDelta = target.avgMspt() - baseline.avgMspt();
        double msptPct = baseline.avgMspt() > 0 ? (msptDelta / baseline.avgMspt()) * 100.0 : 0.0;

        double p95MsptDelta = target.p95Mspt() - baseline.p95Mspt();

        double peakHeapDeltaMb = (target.peakHeapBytes() - baseline.peakHeapBytes()) / (1024.0 * 1024.0);

        List<String> caveats = new ArrayList<>();
        boolean comparable = true;

        if (baseline.scenario() != target.scenario()) {
            caveats.add("Scenarios differ (" + baseline.scenario().getDisplayName() + " vs " + target.scenario().getDisplayName() + "): comparing different workloads is not a direct A/B test.");
            comparable = false;
        }
        if (baseline.worldSeed() != null && target.worldSeed() != null && !baseline.worldSeed().equals(target.worldSeed())) {
            caveats.add("World seeds differ: terrain geometry and mob density may vary between test worlds.");
            comparable = false;
        }
        if (baseline.startCoordinates() != null && target.startCoordinates() != null && !baseline.startCoordinates().equals(target.startCoordinates())) {
            caveats.add("Start coordinates differ (" + baseline.startCoordinates() + " vs " + target.startCoordinates() + "): tests did not start at the same anchor point.");
            comparable = false;
        }
        if (Math.abs(baseline.durationMs() - target.durationMs()) > 3000) {
            caveats.add("Benchmark durations differ significantly: sample volume is asymmetric.");
        }

        ComparisonVerdict verdict;
        // Evaluate primary improvements/regressions (Higher FPS is good, Lower MSPT is good)
        if (fpsPct >= 12.0 || msptPct <= -15.0) {
            verdict = ComparisonVerdict.SIGNIFICANT_IMPROVEMENT;
        } else if (fpsPct >= 5.0 || msptPct <= -6.0) {
            verdict = ComparisonVerdict.MODERATE_IMPROVEMENT;
        } else if (fpsPct <= -12.0 || msptPct >= 15.0) {
            verdict = ComparisonVerdict.SIGNIFICANT_REGRESSION;
        } else if (fpsPct <= -5.0 || msptPct >= 6.0) {
            verdict = ComparisonVerdict.MODERATE_REGRESSION;
        } else {
            verdict = ComparisonVerdict.NEGLIGIBLE_CHANGE;
        }

        return new BenchmarkComparison(
                baseline,
                target,
                fpsDelta,
                fpsPct,
                p1LowDelta,
                p1LowPct,
                msptDelta,
                msptPct,
                p95MsptDelta,
                peakHeapDeltaMb,
                verdict,
                comparable,
                caveats
        );
    }
}
