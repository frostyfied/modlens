package com.modlens.core.model;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * An actionable diagnostic finding produced by the Modlens analysis engine.
 *
 * @param id               unique identifier of the finding rule (e.g. "server-tick-lag")
 * @param category         diagnostic category (Server tick, Client frame rate, Memory, etc.)
 * @param title            concise plain-language title
 * @param explanation      detailed explanation of the problem
 * @param severity         severity level (CRITICAL, HIGH, MEDIUM, LOW, INFO)
 * @param confidence       confidence level (HIGH, MEDIUM, LOW)
 * @param suspectedModId   optional suspected mod ID (null if unassigned or engine/JVM)
 * @param evidence         concrete supporting evidence items
 * @param recommendation   structured recommendation with explanation, verification step, and caveats
 * @param timestampEpochMs epoch millisecond timestamp when the finding was diagnosed
 */
public record DiagnosticFinding(
        String id,
        DiagnosticCategory category,
        String title,
        String explanation,
        Severity severity,
        Confidence confidence,
        String suspectedModId,
        List<DiagnosticEvidence> evidence,
        DiagnosticRecommendation recommendation,
        long timestampEpochMs
) {
    public DiagnosticFinding {
        Objects.requireNonNull(id, "id cannot be null");
        Objects.requireNonNull(category, "category cannot be null");
        Objects.requireNonNull(title, "title cannot be null");
        Objects.requireNonNull(explanation, "explanation cannot be null");
        Objects.requireNonNull(severity, "severity cannot be null");
        Objects.requireNonNull(confidence, "confidence cannot be null");
        Objects.requireNonNull(recommendation, "recommendation cannot be null");
        evidence = evidence != null ? List.copyOf(evidence) : Collections.emptyList();
    }
}
