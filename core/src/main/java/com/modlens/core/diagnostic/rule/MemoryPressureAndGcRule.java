package com.modlens.core.diagnostic.rule;

import com.modlens.core.diagnostic.engine.AnalysisContext;
import com.modlens.core.diagnostic.engine.TelemetryWindowSummary;
import com.modlens.core.model.Confidence;
import com.modlens.core.model.DiagnosticCategory;
import com.modlens.core.model.DiagnosticEvidence;
import com.modlens.core.model.DiagnosticFinding;
import com.modlens.core.model.DiagnosticRecommendation;
import com.modlens.core.model.Severity;
import com.modlens.core.profiler.model.ProfilingReport;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Diagnostic rule detecting JVM memory pressure, heap exhaustion, and disruptive GC pause times.
 */
public class MemoryPressureAndGcRule implements DiagnosticRule {

    public static final String RULE_ID = "memory-pressure-and-gc";

    @Override
    public String ruleId() {
        return RULE_ID;
    }

    @Override
    public String ruleName() {
        return "Memory Pressure & Garbage Collection Pauses";
    }

    @Override
    public Optional<DiagnosticFinding> evaluate(AnalysisContext context) {
        TelemetryWindowSummary summary = context.telemetrySummary();
        Optional<ProfilingReport> reportOpt = context.getProfilingReport();

        double utilPct = summary.heapUtilizationPercent();
        long maxHeapMb = summary.latestHeapMaxBytes() / (1024 * 1024);
        long avgHeapMb = summary.avgHeapUsedBytes() / (1024 * 1024);

        double longestGcPauseMs = 0.0;
        double totalGcPauseMs = 0.0;
        double gcFraction = 0.0;
        int gcCount = 0;

        if (reportOpt.isPresent()) {
            ProfilingReport report = reportOpt.get();
            longestGcPauseMs = report.longestGcPauseMs();
            totalGcPauseMs = report.totalGcPauseMs();
            gcCount = report.gcPauses().size();
            if (report.durationMs() > 0) {
                gcFraction = (totalGcPauseMs / report.durationMs()) * 100.0;
            }
        }

        // Check if any threshold is violated
        boolean highHeap = utilPct >= 80.0 && maxHeapMb > 0;
        boolean longGcPause = longestGcPauseMs >= 60.0;
        boolean heavyGcTime = gcFraction >= 4.0;

        if (!highHeap && !longGcPause && !heavyGcTime) {
            return Optional.empty();
        }

        // Severity assessment
        Severity severity;
        if (longestGcPauseMs >= 250.0 || utilPct >= 92.0 || gcFraction >= 12.0) {
            severity = Severity.CRITICAL;
        } else if (longestGcPauseMs >= 100.0 || utilPct >= 85.0 || gcFraction >= 6.0) {
            severity = Severity.HIGH;
        } else {
            severity = Severity.MEDIUM;
        }

        Confidence confidence = reportOpt.isPresent() ? Confidence.HIGH : Confidence.MEDIUM;

        List<DiagnosticEvidence> evidenceList = new ArrayList<>();
        if (maxHeapMb > 0) {
            evidenceList.add(new DiagnosticEvidence("Configured Max Heap (-Xmx)", maxHeapMb + " MB", "Allocated JVM ceiling"));
            evidenceList.add(new DiagnosticEvidence("Average Heap Occupancy", avgHeapMb + " MB", String.format("%.1f%% of allocated memory", utilPct)));
        }

        if (reportOpt.isPresent() && gcCount > 0) {
            evidenceList.add(new DiagnosticEvidence(
                    "Longest GC Pause",
                    String.format("%.1f ms", longestGcPauseMs),
                    "Threshold: <= 50.0 ms (pauses > 100ms cause visible hitching)"
            ));
            evidenceList.add(new DiagnosticEvidence(
                    "Total Time in GC",
                    String.format("%.1f ms (%.1f%% of session)", totalGcPauseMs, gcFraction),
                    gcCount + " garbage collection event(s) recorded"
            ));
        }

        String title;
        DiagnosticRecommendation recommendation;

        if (longGcPause && longestGcPauseMs >= 100.0) {
            title = String.format("Severe Garbage Collection Pauses (Longest: %.1f ms)", longestGcPauseMs);
            recommendation = new DiagnosticRecommendation(
                    "Increase JVM heap memory (-Xmx) by 1-2 GB and ensure modern G1GC arguments are used.",
                    "Stop-the-world garbage collection pauses are freezing the game loop for " + String.format("%.1f ms", longestGcPauseMs) + ", exceeding the 50 ms per-frame budget and causing periodic stuttering.",
                    "Set launcher JVM arguments to at least -Xmx6G (or -Xmx8G for large modpacks) and test whether longest GC pause drops under 50 ms in the CPU Profiler tab.",
                    "Allocating excessively large heaps (>12GB) without proper G1GC tuning can sometimes produce longer collection pauses."
            );
        } else {
            title = String.format("High Heap Memory Pressure (%.1f%% of %d MB Used)", utilPct, maxHeapMb);
            recommendation = new DiagnosticRecommendation(
                    "Increase allocated RAM in your launcher settings (e.g. from " + maxHeapMb + " MB to " + Math.max(6144, maxHeapMb + 2048) + " MB).",
                    "The JVM heap is running near capacity (" + String.format("%.1f%%", utilPct) + "), forcing frequent GC sweeps and creating risk of OutOfMemory crashes.",
                    "Adjust the launcher's maximum memory slider, restart Minecraft, and verify heap occupancy stays below 75% in the Live Telemetry Stream.",
                    "If memory continues to climb steadily without dropping after GC, a mod may have a memory leak retaining block entities or chunk caches."
            );
        }

        String explanation = String.format(
                "JVM heap utilization reached %.1f%% of %d MB.%s",
                utilPct, maxHeapMb,
                reportOpt.isPresent() && gcCount > 0
                        ? String.format(" During profiling, %d GC event(s) caused %.1f ms of total pause time, with a peak pause of %.1f ms.", gcCount, totalGcPauseMs, longestGcPauseMs)
                        : ""
        );

        return Optional.of(new DiagnosticFinding(
                RULE_ID,
                DiagnosticCategory.MEMORY_AND_GC,
                title,
                explanation,
                severity,
                confidence,
                null,
                evidenceList,
                recommendation,
                context.analysisTimestampEpochMs()
        ));
    }
}
