package com.modlens.core.benchmark;

import java.util.List;
import java.util.Map;

/** Frame intervals in capture order, measured between consecutive render completions. */
public record RunEvidence(int schemaVersion, BenchmarkConfig config, List<Double> frameTimesMs,
                          List<Double> tickTimesMs, Map<String, String> settings,
                          double p50FrameMs, double p95FrameMs, double p99FrameMs,
                          long framesOver50Ms, double achievedTps, List<Double> chunkReadyMs, List<Double> serverRoundTripMs) {
    public RunEvidence {
        frameTimesMs = List.copyOf(frameTimesMs);
        tickTimesMs = List.copyOf(tickTimesMs);
        chunkReadyMs = chunkReadyMs == null ? List.of() : List.copyOf(chunkReadyMs);
        serverRoundTripMs = serverRoundTripMs == null ? List.of() : List.copyOf(serverRoundTripMs);
        settings = Map.copyOf(settings);
    }
    public double chunkP95Ms() {
        return BenchmarkResult.calculatePercentile(chunkReadyMs.stream().sorted().toList(), 95);
    }
}
