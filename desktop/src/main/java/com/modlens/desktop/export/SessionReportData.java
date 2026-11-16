package com.modlens.desktop.export;

import com.modlens.core.benchmark.BenchmarkResult;
import com.modlens.core.diagnostic.engine.TelemetryWindowSummary;
import com.modlens.core.model.DiagnosticFinding;
import com.modlens.core.model.EnvironmentInfo;
import com.modlens.core.profiler.model.ProfilingReport;
import com.modlens.core.startup.StartupReport;

import java.util.Collections;
import java.util.List;

/**
 * Container holding all session performance diagnostics, metrics, and benchmarks for export.
 */
public record SessionReportData(
        EnvironmentInfo environmentInfo,
        TelemetryWindowSummary telemetrySummary,
        StartupReport startupReport,
        ProfilingReport profilingReport,
        List<DiagnosticFinding> findings,
        List<BenchmarkResult> benchmarks,
        long exportTimestampEpochMs
) {
    public SessionReportData {
        findings = findings == null ? Collections.emptyList() : List.copyOf(findings);
        benchmarks = benchmarks == null ? Collections.emptyList() : List.copyOf(benchmarks);
    }
}
