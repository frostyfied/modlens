package com.modlens.core.diagnostic.rule;

import com.modlens.core.diagnostic.engine.AnalysisContext;
import com.modlens.core.model.Confidence;
import com.modlens.core.model.DiagnosticCategory;
import com.modlens.core.model.DiagnosticEvidence;
import com.modlens.core.model.DiagnosticFinding;
import com.modlens.core.model.DiagnosticRecommendation;
import com.modlens.core.model.ModInfo;
import com.modlens.core.model.Severity;
import com.modlens.core.profiler.model.ExecutionHotspot;
import com.modlens.core.profiler.model.ProfilingReport;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Diagnostic rule identifying any specific mod that monopolizes a disproportionate share of CPU time.
 */
public class ModHotspotDominanceRule implements DiagnosticRule {

    public static final String RULE_ID = "mod-hotspot-dominance";
    private static final double DOMINANCE_THRESHOLD_PERCENT = 18.0;

    @Override
    public String ruleId() {
        return RULE_ID;
    }

    @Override
    public String ruleName() {
        return "Mod CPU Hotspot Dominance";
    }

    @Override
    public Optional<DiagnosticFinding> evaluate(AnalysisContext context) {
        if (context.getProfilingReport().isEmpty()) {
            return Optional.empty();
        }

        ProfilingReport report = context.getProfilingReport().get();
        if (report.totalExecutionSamples() < 10) {
            return Optional.empty();
        }

        // Find the top third-party mod consuming excessive CPU
        String dominatingModId = null;
        double dominatingPercent = 0.0;
        long dominatingSamples = 0L;

        for (Map.Entry<String, Double> entry : report.modPercentages().entrySet()) {
            String modId = entry.getKey();
            if ("minecraft".equalsIgnoreCase(modId) || "forge".equalsIgnoreCase(modId) || "neoforge".equalsIgnoreCase(modId) || "jvm".equalsIgnoreCase(modId) || "other".equalsIgnoreCase(modId)) {
                continue;
            }

            double percent = entry.getValue();
            if (percent >= DOMINANCE_THRESHOLD_PERCENT) {
                if (percent > dominatingPercent) {
                    dominatingModId = modId;
                    dominatingPercent = percent;
                    dominatingSamples = report.samplesByMod().getOrDefault(modId, 0L);
                }
            }
        }

        if (dominatingModId == null || dominatingPercent <= 0.0) {
            return Optional.empty();
        }

        double percent = dominatingPercent;
        Severity severity;
        if (percent >= 40.0) {
            severity = Severity.CRITICAL;
        } else if (percent >= 25.0) {
            severity = Severity.HIGH;
        } else {
            severity = Severity.MEDIUM;
        }

        // Find the top method for this mod
        ExecutionHotspot topMethod = null;
        for (ExecutionHotspot hotspot : report.topHotspots()) {
            if (dominatingModId.equalsIgnoreCase(hotspot.attributedModId())) {
                topMethod = hotspot;
                break;
            }
        }

        String modDisplayName = dominatingModId;
        Optional<ModInfo> modInfo = context.findModById(dominatingModId);
        if (modInfo.isPresent()) {
            modDisplayName = modInfo.get().displayName();
        }

        List<DiagnosticEvidence> evidenceList = new ArrayList<>();
        evidenceList.add(new DiagnosticEvidence(
                "Mod CPU Consumption",
                String.format("%.1f%% of total CPU", percent),
                String.format("%d of %d execution samples", dominatingSamples, report.totalExecutionSamples())
        ));

        if (topMethod != null) {
            evidenceList.add(new DiagnosticEvidence(
                    "Primary Offending Method",
                    topMethod.method().className() + "." + topMethod.method().methodName() + "()",
                    String.format("%.1f%% of total CPU (%d samples)", topMethod.percentOfTotal(), topMethod.sampleCount())
            ));
        }

        evidenceList.add(new DiagnosticEvidence(
                "Profiling Session Duration",
                String.format("%.1f seconds", report.durationMs() / 1000.0),
                "Native Java Flight Recorder sampling window"
        ));

        String title = String.format("Mod '%s' Consuming %.1f%% of CPU Execution Time", modDisplayName, percent);
        String explanation = String.format(
                "During the profiling session, methods belonging to mod '%s' (mod ID: %s) accounted for %.1f%% of all recorded CPU execution samples.%s",
                modDisplayName, dominatingModId, percent,
                topMethod != null ? " The primary method is " + topMethod.method().methodName() + "()." : ""
        );

        DiagnosticRecommendation recommendation = new DiagnosticRecommendation(
                "Inspect machines, logistics, or entities added by '" + modDisplayName + "' in currently loaded chunks.",
                "High CPU consumption in a single mod often stems from rapid tick loops, inefficient network/energy transfer calculations, or large numbers of ticking tile entities.",
                "Temporarily disconnect or space out dense setups from '" + modDisplayName + "', re-run a 30-second profile in the CPU Profiler tab, and check if its CPU share drops below 10%.",
                "Some mods perform legitimate heavy computations during initial startup or world load; verify if CPU usage remains high after world settling."
        );

        return Optional.of(new DiagnosticFinding(
                RULE_ID + "-" + dominatingModId,
                DiagnosticCategory.MOD_HOTSPOT,
                title,
                explanation,
                severity,
                Confidence.HIGH,
                dominatingModId,
                evidenceList,
                recommendation,
                context.analysisTimestampEpochMs()
        ));
    }
}
