package com.modlens.core.diagnostic.rule;

import com.modlens.core.diagnostic.engine.AnalysisContext;
import com.modlens.core.diagnostic.engine.TelemetryWindowSummary;
import com.modlens.core.model.Confidence;
import com.modlens.core.model.DiagnosticCategory;
import com.modlens.core.model.DiagnosticEvidence;
import com.modlens.core.model.DiagnosticFinding;
import com.modlens.core.model.DiagnosticRecommendation;
import com.modlens.core.model.Severity;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Diagnostic rule distinguishing between distinct chunk performance bottlenecks:
 * world generation worker queue saturation, disk storage loading, and heavy saving I/O.
 */
public class WorldGenAndChunkRule implements DiagnosticRule {

    public static final String RULE_ID = "worldgen-and-chunk-bottleneck";

    @Override
    public String ruleId() {
        return RULE_ID;
    }

    @Override
    public String ruleName() {
        return "World Generation & Chunk Queue Saturation";
    }

    @Override
    public Optional<DiagnosticFinding> evaluate(AnalysisContext context) {
        TelemetryWindowSummary summary = context.telemetrySummary();

        int maxTasks = summary.maxPendingTasks();
        int genChunks = summary.generatedChunkCount();
        int diskLoadedChunks = summary.loadedFromStorageChunkCount();
        int savedChunks = summary.savedChunkCount();
        double avgMspt = summary.avgMspt();

        // 1. Scenario: Worker Queue Saturation & World Generation Overrun
        boolean queueSaturated = maxTasks >= 35;
        boolean heavyGeneration = genChunks >= 15 && avgMspt >= 45.0;

        if (queueSaturated || heavyGeneration) {
            Severity severity;
            if (maxTasks >= 100 || (genChunks >= 30 && avgMspt >= 65.0)) {
                severity = Severity.CRITICAL;
            } else if (maxTasks >= 50 || genChunks >= 15) {
                severity = Severity.HIGH;
            } else {
                severity = Severity.MEDIUM;
            }

            List<DiagnosticEvidence> evidenceList = new ArrayList<>();
            evidenceList.add(new DiagnosticEvidence(
                    "Pending Chunk Tasks Queue",
                    maxTasks + " tasks queued",
                    "Threshold: <= 20 tasks (indicates worker thread pool backlog)"
            ));
            evidenceList.add(new DiagnosticEvidence(
                    "Newly Generated Chunks",
                    genChunks + " chunks generated",
                    "Terrain, noise, biomes, and structures computed from scratch"
            ));
            evidenceList.add(new DiagnosticEvidence(
                    "Loaded from Storage Chunks",
                    diskLoadedChunks + " chunks read from disk",
                    "Already existing world chunks loaded without generation"
            ));

            if (avgMspt > 0) {
                evidenceList.add(new DiagnosticEvidence(
                        "Average MSPT during Generation",
                        String.format("%.1f ms", avgMspt),
                        "Target: <= 50.0 ms"
                ));
            }

            String title = String.format("World Generation Queue Saturation (%d Pending Tasks, %d New Chunks)", maxTasks, genChunks);
            String explanation = String.format(
                    "The server chunk generation system is overwhelmed with %d pending chunk tasks. %d new chunk(s) were generated from scratch while %d chunk(s) were loaded from storage. Generation coincided with queued work. Profile worker stacks to identify the expensive stage.",
                    maxTasks, genChunks, diskLoadedChunks
            );

            DiagnosticRecommendation recommendation = new DiagnosticRecommendation(
                    "Pre-generate world chunks using a pregen mod (e.g. Chunky) or reduce exploration flight speeds.",
                    "Calculating terrain noise, biomes, and modded structures in real-time places severe computational strain on server worker threads. Pre-generating the world converts expensive generation into lightweight disk reads.",
                    "Wait in place until pending chunk tasks drain to under 10, then confirm in the Live Telemetry Stream that MSPT stabilizes under 35 ms.",
                    "Modded biomes with dense custom features (trees, dungeons, ore clusters) significantly increase generation duration compared to vanilla."
            );

            return Optional.of(new DiagnosticFinding(
                    RULE_ID + "-generation",
                    DiagnosticCategory.WORLD_GEN,
                    title,
                    explanation,
                    severity,
                    Confidence.MEDIUM,
                    null,
                    evidenceList,
                    recommendation,
                    context.analysisTimestampEpochMs()
            ));
        }

        // 2. Scenario: Heavy Chunk Saving & Disk I/O Overhead
        if (savedChunks >= 30 && avgMspt >= 50.0) {
            Severity severity = savedChunks >= 60 || avgMspt >= 70.0 ? Severity.HIGH : Severity.MEDIUM;

            List<DiagnosticEvidence> evidenceList = new ArrayList<>();
            evidenceList.add(new DiagnosticEvidence(
                    "Saved Chunks to Disk",
                    savedChunks + " chunks written",
                    "Threshold: >= 30 save events in the window"
            ));
            evidenceList.add(new DiagnosticEvidence(
                    "Server Tick Time (MSPT)",
                    String.format("%.1f ms", avgMspt),
                    "Elevated tick latency during disk serialization"
            ));

            String title = String.format("Chunk Saving & Disk I/O Overhead (%d Chunks Written)", savedChunks);
            String explanation = String.format(
                    "Recorded %d chunk save events in a window averaging %.1f ms per tick. Disk latency was not measured.",
                    savedChunks, avgMspt
            );

            DiagnosticRecommendation recommendation = new DiagnosticRecommendation(
                    "Ensure Minecraft is running on a high-speed SSD/NVMe drive and avoid frequent manual /save-all commands.",
                    "Writing dozens of serialized chunk NBT files simultaneously can stall disk I/O controllers, particularly on mechanical HDDs or networked drives.",
                    "Monitor MSPT in the Live Telemetry Stream after disk save completes to confirm performance recovers immediately.",
                    "Large numbers of modified block entities (hoppers, storage drawers, machines) increase the serialized NBT byte payload per chunk."
            );

            return Optional.of(new DiagnosticFinding(
                    RULE_ID + "-saving",
                    DiagnosticCategory.WORLD_GEN,
                    title,
                    explanation,
                    severity,
                    Confidence.MEDIUM,
                    null,
                    evidenceList,
                    recommendation,
                    context.analysisTimestampEpochMs()
            ));
        }

        return Optional.empty();
    }
}
