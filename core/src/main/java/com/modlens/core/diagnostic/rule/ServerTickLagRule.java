package com.modlens.core.diagnostic.rule;

import com.modlens.core.diagnostic.engine.AnalysisContext;
import com.modlens.core.diagnostic.engine.TelemetryWindowSummary;
import com.modlens.core.model.Confidence;
import com.modlens.core.model.DiagnosticCategory;
import com.modlens.core.model.DiagnosticEvidence;
import com.modlens.core.model.DiagnosticFinding;
import com.modlens.core.model.DiagnosticRecommendation;
import com.modlens.core.model.Severity;
import com.modlens.core.profiler.model.ExecutionHotspot;
import com.modlens.core.profiler.model.ProfilingReport;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Diagnostic rule detecting server tick lag, high MSPT, and correlating with offending mod hotspots.
 */
public class ServerTickLagRule implements DiagnosticRule {

    public static final String RULE_ID = "server-tick-lag";
    private static final double TICK_BUDGET_MS = 50.0;

    @Override
    public String ruleId() {
        return RULE_ID;
    }

    @Override
    public String ruleName() {
        return "Server Tick Lag & MSPT Overrun";
    }

    @Override
    public Optional<DiagnosticFinding> evaluate(AnalysisContext context) {
        TelemetryWindowSummary summary = context.telemetrySummary();

        // Need at least some tick samples to evaluate
        if (summary.tickSampleCount() < 3) {
            return Optional.empty();
        }

        double avgMspt = summary.avgMspt();
        double p95Mspt = summary.p95Mspt();

        // If MSPT is within safe budget and no significant spikes
        if (avgMspt <= 40.0 && p95Mspt <= 55.0) {
            return Optional.empty();
        }

        // Determine Severity
        Severity severity;
        if (avgMspt >= 75.0 || p95Mspt >= 100.0) {
            severity = Severity.CRITICAL;
        } else if (avgMspt >= 50.0 || p95Mspt >= 70.0) {
            severity = Severity.HIGH;
        } else {
            severity = Severity.MEDIUM;
        }

        double estimatedTps = Math.min(20.0, 1000.0 / Math.max(1.0, avgMspt));

        List<DiagnosticEvidence> evidenceList = new ArrayList<>();
        evidenceList.add(new DiagnosticEvidence("Average MSPT", String.format("%.1f ms", avgMspt), "Budget: <= 50.0 ms (20 TPS)"));
        evidenceList.add(new DiagnosticEvidence("95th Percentile MSPT", String.format("%.1f ms", p95Mspt), "Reflects tick spikes and stutter"));
        evidenceList.add(new DiagnosticEvidence("Estimated TPS", String.format("%.1f / 20.0", estimatedTps), "Server tick frequency"));

        if (summary.latestEntityCount() > 0) {
            evidenceList.add(new DiagnosticEvidence("Active Entities", String.valueOf(summary.latestEntityCount()), "Entities in active chunks"));
        }

        // Check if JFR profiling report attributes this to a specific mod
        String suspectedModId = null;
        Confidence confidence = Confidence.MEDIUM;
        ExecutionHotspot topOffendingHotspot = null;

        if (context.getProfilingReport().isPresent()) {
            ProfilingReport report = context.getProfilingReport().get();

            // Check top mod breakdown
            for (Map.Entry<String, Double> entry : report.modPercentages().entrySet()) {
                String modId = entry.getKey();
                if ("minecraft".equalsIgnoreCase(modId) || "forge".equalsIgnoreCase(modId) || "neoforge".equalsIgnoreCase(modId) || "jvm".equalsIgnoreCase(modId) || "other".equalsIgnoreCase(modId)) {
                    continue; // Skip vanilla/loader for specific mod attribution
                }
                double pct = entry.getValue();
                if (pct >= 15.0) {
                    suspectedModId = modId;
                    confidence = Confidence.HIGH;
                    break;
                }
            }

            // Find top method hotspot
            for (ExecutionHotspot hotspot : report.topHotspots()) {
                if (hotspot.isModCode()) {
                    topOffendingHotspot = hotspot;
                    if (suspectedModId == null && hotspot.percentOfTotal() >= 12.0) {
                        suspectedModId = hotspot.attributedModId();
                        confidence = Confidence.HIGH;
                    }
                    break;
                }
            }

            if (topOffendingHotspot != null) {
                evidenceList.add(new DiagnosticEvidence(
                        "Top Mod Hotspot",
                        topOffendingHotspot.attributedModId() + " -> " + topOffendingHotspot.method().methodName() + "()",
                        String.format("%.1f%% of CPU execution time (%d samples)", topOffendingHotspot.percentOfTotal(), topOffendingHotspot.sampleCount())
                ));
            }
        }

        // Build Title and Recommendation
        String title;
        DiagnosticRecommendation recommendation;

        if (suspectedModId != null) {
            title = String.format("Server Tick Lag Attributed to Mod '%s' (MSPT: %.1f ms)", suspectedModId, avgMspt);
            recommendation = new DiagnosticRecommendation(
                    "Inspect or optimize machines, blocks, or entities belonging to mod '" + suspectedModId + "'.",
                    "Telemetry and execution sampling indicate that mod '" + suspectedModId + "' is occupying significant CPU time in the server tick loop, pushing tick times past the 50 ms budget and reducing TPS.",
                    "Use the CPU Profiler tab to re-run a benchmark after reducing or spacing out complex setups from '" + suspectedModId + "', and verify MSPT falls below 40 ms.",
                    "Ensure other high-density automations or mob farms in the same chunk are not compounding the load."
            );
        } else {
            title = String.format("High Server Tick Time (MSPT: %.1f ms, TPS: %.1f)", avgMspt, estimatedTps);
            recommendation = new DiagnosticRecommendation(
                    "Reduce server simulation distance or clear excessive active entities in ticking chunks.",
                    "The server tick duration exceeds the 50 ms budget, causing tick lag and lowering overall TPS. Reducing simulation distance (e.g. from 10 to 6 or 8) lowers the number of ticked chunks and entities.",
                    "Monitor the Live Telemetry Stream after lowering simulation distance or running /kill @e[type=...] in a test world to confirm MSPT stabilizes below 40 ms.",
                    "Heavy chunk generation or asynchronous save operations can also cause temporary MSPT spikes."
            );
        }

        String explanation = String.format(
                "Minecraft requires server ticks to finish within 50.0 ms to maintain 20.0 TPS. The current average tick time is %.1f ms (P95: %.1f ms), resulting in an estimated tick rate of %.1f TPS.%s",
                avgMspt, p95Mspt, estimatedTps,
                suspectedModId != null ? " Profiling shows mod '" + suspectedModId + "' is the primary CPU contributor." : ""
        );

        return Optional.of(new DiagnosticFinding(
                RULE_ID,
                DiagnosticCategory.SERVER_TICK,
                title,
                explanation,
                severity,
                confidence,
                suspectedModId,
                evidenceList,
                recommendation,
                context.analysisTimestampEpochMs()
        ));
    }
}
