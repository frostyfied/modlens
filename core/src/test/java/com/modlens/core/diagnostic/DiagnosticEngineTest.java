package com.modlens.core.diagnostic;

import com.modlens.core.diagnostic.engine.AnalysisContext;
import com.modlens.core.diagnostic.engine.DiagnosticEngine;
import com.modlens.core.diagnostic.engine.TelemetryWindowSummary;
import com.modlens.core.diagnostic.rule.DiagnosticRule;
import com.modlens.core.model.Confidence;
import com.modlens.core.model.DiagnosticCategory;
import com.modlens.core.model.DiagnosticFinding;
import com.modlens.core.model.DiagnosticRecommendation;
import com.modlens.core.model.Severity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DiagnosticEngineTest {

    @Test
    void testEngineRanksBySeverityThenConfidence() {
        DiagnosticEngine engine = new DiagnosticEngine();

        DiagnosticRecommendation dummyRec = new DiagnosticRecommendation("Action", "Explanation", "Verify", "Notes");

        // Rule A produces MEDIUM severity, HIGH confidence
        engine.registerRule(new DiagnosticRule() {
            public String ruleId() { return "rule-a"; }
            public String ruleName() { return "Rule A"; }
            public Optional<DiagnosticFinding> evaluate(AnalysisContext ctx) {
                return Optional.of(new DiagnosticFinding("rule-a", DiagnosticCategory.SERVER_TICK, "Medium Issue", "Desc", Severity.MEDIUM, Confidence.HIGH, null, List.of(), dummyRec, 1000L));
            }
        });

        // Rule B produces CRITICAL severity, MEDIUM confidence
        engine.registerRule(new DiagnosticRule() {
            public String ruleId() { return "rule-b"; }
            public String ruleName() { return "Rule B"; }
            public Optional<DiagnosticFinding> evaluate(AnalysisContext ctx) {
                return Optional.of(new DiagnosticFinding("rule-b", DiagnosticCategory.MEMORY_AND_GC, "Critical Issue", "Desc", Severity.CRITICAL, Confidence.MEDIUM, null, List.of(), dummyRec, 1000L));
            }
        });

        // Rule C produces HIGH severity, LOW confidence
        engine.registerRule(new DiagnosticRule() {
            public String ruleId() { return "rule-c"; }
            public String ruleName() { return "Rule C"; }
            public Optional<DiagnosticFinding> evaluate(AnalysisContext ctx) {
                return Optional.of(new DiagnosticFinding("rule-c", DiagnosticCategory.CLIENT_FRAMETIME, "High Issue Low Conf", "Desc", Severity.HIGH, Confidence.LOW, null, List.of(), dummyRec, 1000L));
            }
        });

        // Rule D produces HIGH severity, HIGH confidence
        engine.registerRule(new DiagnosticRule() {
            public String ruleId() { return "rule-d"; }
            public String ruleName() { return "Rule D"; }
            public Optional<DiagnosticFinding> evaluate(AnalysisContext ctx) {
                return Optional.of(new DiagnosticFinding("rule-d", DiagnosticCategory.MOD_HOTSPOT, "High Issue High Conf", "Desc", Severity.HIGH, Confidence.HIGH, "mod1", List.of(), dummyRec, 1000L));
            }
        });

        AnalysisContext ctx = new AnalysisContext(TelemetryWindowSummary.EMPTY, null, List.of(), 1000L);
        List<DiagnosticFinding> findings = engine.analyze(ctx);

        assertEquals(4, findings.size());
        // Rank 1: CRITICAL (Rule B)
        assertEquals("rule-b", findings.get(0).id());
        // Rank 2: HIGH with HIGH confidence (Rule D)
        assertEquals("rule-d", findings.get(1).id());
        // Rank 3: HIGH with LOW confidence (Rule C)
        assertEquals("rule-c", findings.get(2).id());
        // Rank 4: MEDIUM (Rule A)
        assertEquals("rule-a", findings.get(3).id());
    }
}
