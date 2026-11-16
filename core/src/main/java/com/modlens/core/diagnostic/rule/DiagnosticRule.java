package com.modlens.core.diagnostic.rule;

import com.modlens.core.diagnostic.engine.AnalysisContext;
import com.modlens.core.model.DiagnosticFinding;

import java.util.Optional;

/**
 * Contract for a deterministic, explainable diagnostic rule.
 */
public interface DiagnosticRule {

    /**
     * Unique identifier for this rule (e.g. "server-tick-lag").
     */
    String ruleId();

    /**
     * Human-readable name of the rule.
     */
    String ruleName();

    /**
     * Evaluates the context and returns a finding if a problem is detected.
     *
     * @param context the analysis context containing telemetry and profiling data
     * @return an Optional containing the finding, or empty if performance is normal
     */
    Optional<DiagnosticFinding> evaluate(AnalysisContext context);
}
