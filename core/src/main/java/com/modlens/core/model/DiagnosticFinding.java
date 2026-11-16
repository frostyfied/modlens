package com.modlens.core.model;

import java.util.Objects;

/**
 * An actionable diagnostic finding produced by the analysis engine.
 *
 * @param id             unique identifier of the finding rule
 * @param title          concise plain-language title
 * @param explanation    detailed explanation of the problem
 * @param severity       severity level
 * @param confidence     confidence level
 * @param suspectedModId optional suspected mod ID (null if unassigned or general)
 * @param recommendation concrete, safe recommendation for the user
 */
public record DiagnosticFinding(
        String id,
        String title,
        String explanation,
        Severity severity,
        Confidence confidence,
        String suspectedModId,
        String recommendation
) {
    public DiagnosticFinding {
        Objects.requireNonNull(id, "id cannot be null");
        Objects.requireNonNull(title, "title cannot be null");
        Objects.requireNonNull(explanation, "explanation cannot be null");
        Objects.requireNonNull(severity, "severity cannot be null");
        Objects.requireNonNull(confidence, "confidence cannot be null");
        Objects.requireNonNull(recommendation, "recommendation cannot be null");
    }
}
