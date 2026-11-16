package com.modlens.core.diagnostic.engine;

import com.modlens.core.model.ModInfo;
import com.modlens.core.profiler.model.ProfilingReport;
import com.modlens.core.startup.StartupReport;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Context provided to diagnostic rules for evaluation.
 * Contains aggregated telemetry metrics, optional JFR profiling report, startup report, and detected mod metadata.
 */
public record AnalysisContext(
        TelemetryWindowSummary telemetrySummary,
        ProfilingReport profilingReport,
        StartupReport startupReport,
        List<ModInfo> installedMods,
        long analysisTimestampEpochMs
) {
    public AnalysisContext {
        if (telemetrySummary == null) {
            telemetrySummary = TelemetryWindowSummary.EMPTY;
        }
        installedMods = installedMods != null ? List.copyOf(installedMods) : Collections.emptyList();
        if (analysisTimestampEpochMs <= 0) {
            analysisTimestampEpochMs = System.currentTimeMillis();
        }
    }

    /**
     * Convenience constructor without startup report.
     */
    public AnalysisContext(
            TelemetryWindowSummary telemetrySummary,
            ProfilingReport profilingReport,
            List<ModInfo> installedMods,
            long analysisTimestampEpochMs
    ) {
        this(telemetrySummary, profilingReport, null, installedMods, analysisTimestampEpochMs);
    }

    public Optional<ProfilingReport> getProfilingReport() {
        return Optional.ofNullable(profilingReport);
    }

    public Optional<StartupReport> getStartupReport() {
        return Optional.ofNullable(startupReport);
    }

    public Optional<ModInfo> findModById(String modId) {
        if (modId == null) return Optional.empty();
        for (ModInfo mod : installedMods) {
            if (mod.modId().equalsIgnoreCase(modId)) {
                return Optional.of(mod);
            }
        }
        return Optional.empty();
    }
}
