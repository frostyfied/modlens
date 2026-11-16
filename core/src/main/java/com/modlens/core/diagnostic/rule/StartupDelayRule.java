package com.modlens.core.diagnostic.rule;

import com.modlens.core.diagnostic.engine.AnalysisContext;
import com.modlens.core.model.Confidence;
import com.modlens.core.model.DiagnosticCategory;
import com.modlens.core.model.DiagnosticEvidence;
import com.modlens.core.model.DiagnosticFinding;
import com.modlens.core.model.DiagnosticRecommendation;
import com.modlens.core.model.Severity;
import com.modlens.core.startup.ModStartupContribution;
import com.modlens.core.startup.StartupPhaseTiming;
import com.modlens.core.startup.StartupReport;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Diagnostic rule analyzing game launch duration to the main menu and identifying slow-loading mods.
 */
public class StartupDelayRule implements DiagnosticRule {

    public static final String RULE_ID = "startup-delay";

    @Override
    public String ruleId() {
        return RULE_ID;
    }

    @Override
    public String ruleName() {
        return "Minecraft Startup & Loading Duration";
    }

    @Override
    public Optional<DiagnosticFinding> evaluate(AnalysisContext context) {
        if (context.getStartupReport().isEmpty()) {
            return Optional.empty();
        }

        StartupReport report = context.getStartupReport().get();
        double totalSeconds = report.totalBootDurationMs() / 1000.0;
        Optional<ModStartupContribution> slowestModOpt = report.getSlowestMod();

        boolean slowBoot = totalSeconds >= 35.0;
        boolean dominatingMod = slowestModOpt.isPresent() && slowestModOpt.get().cpuPercentOfBoot() >= 20.0;

        if (!slowBoot && !dominatingMod) {
            return Optional.empty();
        }

        Severity severity;
        if (totalSeconds >= 90.0 || (slowestModOpt.isPresent() && slowestModOpt.get().cpuPercentOfBoot() >= 40.0)) {
            severity = Severity.CRITICAL;
        } else if (totalSeconds >= 50.0 || (slowestModOpt.isPresent() && slowestModOpt.get().cpuPercentOfBoot() >= 25.0)) {
            severity = Severity.HIGH;
        } else {
            severity = Severity.MEDIUM;
        }

        List<DiagnosticEvidence> evidenceList = new ArrayList<>();
        evidenceList.add(new DiagnosticEvidence(
                "Total Startup Duration",
                String.format("%.1f seconds", totalSeconds),
                "Time from process spawn to TitleScreen ready (Target: <= 30.0 s)"
        ));

        String suspectedModId = null;
        if (slowestModOpt.isPresent()) {
            ModStartupContribution slowest = slowestModOpt.get();
            suspectedModId = slowest.modId();
            evidenceList.add(new DiagnosticEvidence(
                    "Slowest Startup Mod",
                    slowest.displayName() + " (" + String.format("%.1f%% of boot CPU", slowest.cpuPercentOfBoot()) + ")",
                    slowest.cpuSampleCount() + " CPU execution samples"
            ));
            evidenceList.add(new DiagnosticEvidence(
                    "Top Loading Method",
                    slowest.topStartupMethod(),
                    "Primary method executed during mod setup"
            ));
        }

        for (StartupPhaseTiming phase : report.phases()) {
            evidenceList.add(new DiagnosticEvidence(
                    phase.phase().getDisplayName(),
                    String.format("%.1f s", phase.durationMs() / 1000.0),
                    phase.phase().getDescription()
            ));
        }

        String title;
        DiagnosticRecommendation recommendation;

        if (suspectedModId != null) {
            title = String.format("Long Startup Duration (%.1f s) \u2014 Dominated by Mod '%s'", totalSeconds, suspectedModId);
            recommendation = new DiagnosticRecommendation(
                    "Check configuration or unnecessary feature registries for mod '" + suspectedModId + "'.",
                    "Mod '" + suspectedModId + "' consumed " + String.format("%.1f%%", slowestModOpt.get().cpuPercentOfBoot()) +
                            " of all CPU time during game loading, substantially lengthening boot time.",
                    "Temporarily remove or adjust configuration for '" + suspectedModId + "' and verify if total startup time drops in the 'Startup & Loading' tab.",
                    "Mods that register hundreds of custom item models, blocks, or recipes naturally require more initialization time."
            );
        } else {
            title = String.format("Elevated Minecraft Startup Time (%.1f seconds to Main Menu)", totalSeconds);
            recommendation = new DiagnosticRecommendation(
                    "Ensure Minecraft is installed on an NVMe/SSD drive and check for memory pressure during asset baking.",
                    "Loading took " + String.format("%.1f", totalSeconds) + " seconds. Asset baking and classloading on slow disks or low memory allocations can cause heavy JVM pauses during startup.",
                    "Review the phase breakdown in the 'Startup & Loading' tab to identify whether delay was in JVM bootstrap, mod setup, or texture baking.",
                    "High-resolution resource packs and complex 3D mod models increase texture stitching and model baking times."
            );
        }

        String explanation = String.format(
                "Minecraft took %.1f seconds to launch and reach the main menu.%s",
                totalSeconds,
                suspectedModId != null
                        ? " Profiling reveals mod '" + suspectedModId + "' was the primary CPU consumer during boot (" +
                          String.format("%.1f%%", slowestModOpt.get().cpuPercentOfBoot()) + ")."
                        : ""
        );

        return Optional.of(new DiagnosticFinding(
                RULE_ID + (suspectedModId != null ? "-" + suspectedModId : ""),
                DiagnosticCategory.STARTUP,
                title,
                explanation,
                severity,
                Confidence.HIGH,
                suspectedModId,
                evidenceList,
                recommendation,
                context.analysisTimestampEpochMs()
        ));
    }
}
