package com.modlens.core.diagnostic.engine;

import com.modlens.core.diagnostic.rule.ClientFrametimeDropRule;
import com.modlens.core.diagnostic.rule.DiagnosticRule;
import com.modlens.core.diagnostic.rule.MemoryPressureAndGcRule;
import com.modlens.core.diagnostic.rule.ModHotspotDominanceRule;
import com.modlens.core.diagnostic.rule.ServerTickLagRule;
import com.modlens.core.diagnostic.rule.StartupDelayRule;
import com.modlens.core.diagnostic.rule.WorldGenAndChunkRule;
import com.modlens.core.model.DiagnosticFinding;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Deterministic diagnostic analysis engine.
 * Coordinates rules, evaluates performance telemetry and JFR profiles, and produces ranked findings.
 */
public class DiagnosticEngine {

    private final List<DiagnosticRule> rules = new ArrayList<>();

    public DiagnosticEngine() {
    }

    /**
     * Creates an engine pre-configured with the default diagnostic rules.
     */
    public static DiagnosticEngine createDefault() {
        DiagnosticEngine engine = new DiagnosticEngine();
        engine.registerRule(new ServerTickLagRule());
        engine.registerRule(new ClientFrametimeDropRule());
        engine.registerRule(new MemoryPressureAndGcRule());
        engine.registerRule(new ModHotspotDominanceRule());
        engine.registerRule(new WorldGenAndChunkRule());
        engine.registerRule(new StartupDelayRule());
        return engine;
    }

    /**
     * Registers a new diagnostic rule.
     */
    public void registerRule(DiagnosticRule rule) {
        Objects.requireNonNull(rule, "rule cannot be null");
        rules.add(rule);
    }

    public List<DiagnosticRule> getRules() {
        return Collections.unmodifiableList(rules);
    }

    /**
     * Analyzes the given context across all registered rules.
     * Findings are ordered by severity descending, then confidence descending.
     *
     * @param context the analysis context
     * @return sorted list of diagnostic findings
     */
    public List<DiagnosticFinding> analyze(AnalysisContext context) {
        Objects.requireNonNull(context, "context cannot be null");

        List<DiagnosticFinding> findings = new ArrayList<>();

        for (DiagnosticRule rule : rules) {
            try {
                Optional<DiagnosticFinding> finding = rule.evaluate(context);
                finding.ifPresent(findings::add);
            } catch (Exception e) {
                // Keep engine resilient against rule failure
                System.err.println("[Modlens] Rule evaluation failed for " + rule.ruleId() + ": " + e.getMessage());
            }
        }

        // Sort: highest severity first, then highest confidence first
        findings.sort(
                Comparator.comparing(DiagnosticFinding::severity)
                        .reversed()
                        .thenComparing(Comparator.comparing(DiagnosticFinding::confidence).reversed())
        );

        return Collections.unmodifiableList(findings);
    }
}
