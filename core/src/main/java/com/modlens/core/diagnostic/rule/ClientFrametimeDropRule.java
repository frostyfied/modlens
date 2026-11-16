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
import java.util.Optional;

/**
 * Diagnostic rule detecting client-side frame-time drops, low FPS, and rendering micro-stutters.
 */
public class ClientFrametimeDropRule implements DiagnosticRule {

    public static final String RULE_ID = "client-frametime-drops";

    @Override
    public String ruleId() {
        return RULE_ID;
    }

    @Override
    public String ruleName() {
        return "Client Frame Drops & Render Stutters";
    }

    @Override
    public Optional<DiagnosticFinding> evaluate(AnalysisContext context) {
        TelemetryWindowSummary summary = context.telemetrySummary();

        if (summary.fpsSampleCount() < 3) {
            return Optional.empty();
        }

        double avgFps = summary.avgFps();
        double p5Fps = summary.p5Fps();
        double minFps = summary.minFps();

        // Normal frame rate
        if (avgFps >= 55.0 && p5Fps >= 40.0) {
            return Optional.empty();
        }

        Severity severity;
        if (avgFps < 25.0 || p5Fps < 15.0) {
            severity = Severity.CRITICAL;
        } else if (avgFps < 45.0 || p5Fps < 25.0) {
            severity = Severity.HIGH;
        } else {
            severity = Severity.MEDIUM;
        }

        List<DiagnosticEvidence> evidenceList = new ArrayList<>();
        evidenceList.add(new DiagnosticEvidence("Average Frame Rate", String.format("%.1f FPS", avgFps), "Target: >= 60.0 FPS"));
        evidenceList.add(new DiagnosticEvidence("5th Percentile FPS (1% Lows)", String.format("%.1f FPS", p5Fps), "Indicates perceived stutter and hitching"));
        evidenceList.add(new DiagnosticEvidence("Minimum Observed FPS", String.format("%.1f FPS", minFps), "Worst observed frame drop"));

        // Check if JFR profiling report reveals client-side renderer or mod hotspots
        String suspectedModId = null;
        Confidence confidence = Confidence.MEDIUM;

        if (context.getProfilingReport().isPresent()) {
            ProfilingReport report = context.getProfilingReport().get();
            for (ExecutionHotspot hotspot : report.topHotspots()) {
                String className = hotspot.method().className().toLowerCase();
                if (hotspot.isModCode() && (className.contains("render") || className.contains("client") || className.contains("model"))) {
                    suspectedModId = hotspot.attributedModId();
                    confidence = Confidence.HIGH;
                    evidenceList.add(new DiagnosticEvidence(
                            "Client Render Hotspot",
                            hotspot.attributedModId() + " -> " + hotspot.method().methodName() + "()",
                            String.format("%.1f%% of sampled CPU time", hotspot.percentOfTotal())
                    ));
                    break;
                }
            }
        }

        String title;
        DiagnosticRecommendation recommendation;

        if (suspectedModId != null) {
            title = String.format("Client Frame Drops Linked to '%s' Rendering (Avg: %.1f FPS)", suspectedModId, avgFps);
            recommendation = new DiagnosticRecommendation(
                    "Check rendering settings, particle effects, or custom block/entity models from mod '" + suspectedModId + "'.",
                    "CPU profiling identified client render routines from mod '" + suspectedModId + "' taking substantial execution time on the client thread.",
                    "Temporarily reduce particle density, toggle off special rendering features in the mod's client configuration, and verify FPS rises above 60.",
                    "If using heavy shaders (e.g. Iris/Oculus), custom mod renderers may interact poorly with shader pipelines."
            );
        } else {
            title = String.format("Low Client Frame Rate & Stutters (Avg: %.1f FPS, Min: %.1f FPS)", avgFps, minFps);
            recommendation = new DiagnosticRecommendation(
                    "Lower render distance, adjust graphics settings to Fast, or reduce particle effects.",
                    "Frame rate is below the 60 FPS standard with significant frame drops (1% lows at " + String.format("%.1f FPS", p5Fps) + "), causing visible gameplay stutter.",
                    "Lower render distance by 2-4 chunks and check if Average FPS improves in the Live Telemetry Stream.",
                    "Ensure Minecraft is using dedicated GPU graphics instead of integrated graphics in OS display settings."
            );
        }

        String explanation = String.format(
                "Client rendering performance is depressed with an average of %.1f FPS and frame stutters dropping as low as %.1f FPS.%s",
                avgFps, minFps,
                suspectedModId != null ? " Client profiling points to rendering work from mod '" + suspectedModId + "'." : ""
        );

        return Optional.of(new DiagnosticFinding(
                RULE_ID,
                DiagnosticCategory.CLIENT_FRAMETIME,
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
