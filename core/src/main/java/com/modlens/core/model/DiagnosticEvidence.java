package com.modlens.core.model;

import java.util.Objects;

/**
 * Concrete measured evidence supporting a diagnostic finding.
 *
 * @param label   short descriptive label of the evidence (e.g. "Average MSPT", "Top Method")
 * @param value   measured value (e.g. "68.4 ms", "18.2% of CPU")
 * @param context context or threshold (e.g. "Threshold: 50.0 ms (target: 20 TPS)")
 */
public record DiagnosticEvidence(
        String label,
        String value,
        String context
) {
    public DiagnosticEvidence {
        Objects.requireNonNull(label, "label cannot be null");
        Objects.requireNonNull(value, "value cannot be null");
        if (context == null) {
            context = "";
        }
    }
}
