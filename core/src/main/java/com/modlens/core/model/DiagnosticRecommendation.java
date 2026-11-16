package com.modlens.core.model;

import java.util.Objects;

/**
 * Concrete, safe recommendation for addressing a diagnostic finding.
 *
 * @param action           short plain-language summary of what the user or admin should do
 * @param explanation      detailed explanation of why this action helps
 * @param verificationStep how to verify whether the suggested change actually helped
 * @param limitations      alternative explanations, caveats, or trade-offs to keep in mind
 */
public record DiagnosticRecommendation(
        String action,
        String explanation,
        String verificationStep,
        String limitations
) {
    public DiagnosticRecommendation {
        Objects.requireNonNull(action, "action cannot be null");
        Objects.requireNonNull(explanation, "explanation cannot be null");
        if (verificationStep == null) {
            verificationStep = "Re-run the profiling session or monitor the live metrics to confirm improvement.";
        }
        if (limitations == null) {
            limitations = "Performance may vary depending on world complexity and player activity.";
        }
    }
}
