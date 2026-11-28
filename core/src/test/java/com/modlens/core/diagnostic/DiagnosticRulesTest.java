package com.modlens.core.diagnostic;

import com.modlens.core.diagnostic.engine.AnalysisContext;
import com.modlens.core.diagnostic.engine.DiagnosticEngine;
import com.modlens.core.diagnostic.engine.TelemetryWindowSummary;
import com.modlens.core.diagnostic.rule.ClientFrametimeDropRule;
import com.modlens.core.diagnostic.rule.MemoryPressureAndGcRule;
import com.modlens.core.diagnostic.rule.ModHotspotDominanceRule;
import com.modlens.core.diagnostic.rule.ServerTickLagRule;
import com.modlens.core.model.Confidence;
import com.modlens.core.model.DiagnosticFinding;
import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;
import com.modlens.core.model.ModInfo;
import com.modlens.core.model.Severity;
import com.modlens.core.profiler.model.ExecutionHotspot;
import com.modlens.core.profiler.model.GcPauseEvent;
import com.modlens.core.profiler.model.MethodRef;
import com.modlens.core.profiler.model.ProfilingReport;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DiagnosticRulesTest {

    @Test
    void testServerTickLagRuleWithoutJfr() {
        List<MetricSample> samples = new ArrayList<>();
        long now = 1000L;
        // 5 samples averaging 65ms (lagging server)
        for (int i = 0; i < 5; i++) {
            samples.add(new MetricSample(MetricType.TICK_TIME_MS, 65.0, now++));
        }

        AnalysisContext context = new AnalysisContext(
                TelemetryWindowSummary.fromSamples(samples),
                null,
                List.of(),
                now
        );

        ServerTickLagRule rule = new ServerTickLagRule();
        Optional<DiagnosticFinding> findingOpt = rule.evaluate(context);

        assertTrue(findingOpt.isPresent());
        DiagnosticFinding finding = findingOpt.get();
        assertEquals(ServerTickLagRule.RULE_ID, finding.id());
        assertEquals(Severity.HIGH, finding.severity());
        assertEquals(Confidence.MEDIUM, finding.confidence());
        assertNull(finding.suspectedModId());
        assertFalse(finding.evidence().isEmpty());
        assertNotNull(finding.recommendation().action());
    }

    @Test
    void testServerTickLagRuleWithJfrAttribution() {
        List<MetricSample> samples = new ArrayList<>();
        long now = 1000L;
        for (int i = 0; i < 5; i++) {
            samples.add(new MetricSample(MetricType.TICK_TIME_MS, 80.0, now++));
        }

        // Mock JFR report attributing 35% CPU to "create"
        MethodRef method = new MethodRef("com.simibubi.create.content.kinetics.SpeedControllerBlockEntity", "tick", "()V", 142);
        ExecutionHotspot hotspot = new ExecutionHotspot(method, 350, 35.0, "create", true);

        ProfilingReport report = new ProfilingReport(
                "rec-1",
                "Lag Test",
                now - 10000L,
                now,
                10000L,
                1000,
                List.of(hotspot),
                List.of(),
                0.0,
                Map.of("create", 350L)
        );

        AnalysisContext context = new AnalysisContext(
                TelemetryWindowSummary.fromSamples(samples),
                report,
                List.of(new ModInfo("create", "Create Mod", "0.5.1")),
                now
        );

        ServerTickLagRule rule = new ServerTickLagRule();
        Optional<DiagnosticFinding> findingOpt = rule.evaluate(context);

        assertTrue(findingOpt.isPresent());
        DiagnosticFinding finding = findingOpt.get();
        assertEquals(Severity.CRITICAL, finding.severity());
        assertEquals(Confidence.HIGH, finding.confidence());
        assertEquals("create", finding.suspectedModId());
        assertTrue(finding.title().contains("create"));
    }

    @Test
    void testClientFrametimeDropRule() {
        List<MetricSample> samples = new ArrayList<>();
        long now = 1000L;
        // 5 FPS samples averaging 22 FPS (severe client stutter)
        for (int i = 0; i < 5; i++) {
            samples.add(new MetricSample(MetricType.FPS, 22.0, now++));
        }

        AnalysisContext context = new AnalysisContext(
                TelemetryWindowSummary.fromSamples(samples),
                null,
                List.of(),
                now
        );

        ClientFrametimeDropRule rule = new ClientFrametimeDropRule();
        Optional<DiagnosticFinding> findingOpt = rule.evaluate(context);

        assertTrue(findingOpt.isPresent());
        DiagnosticFinding finding = findingOpt.get();
        assertEquals(ClientFrametimeDropRule.RULE_ID, finding.id());
        assertEquals(Severity.CRITICAL, finding.severity());
        assertFalse(finding.evidence().isEmpty());
    }

    @Test
    void testMemoryPressureAndGcRuleWithPauses() {
        long maxBytes = 4L * 1024 * 1024 * 1024; // 4GB
        long usedBytes = (long) (3.6 * 1024 * 1024 * 1024); // 90%
        long now = 1000L;

        List<MetricSample> samples = List.of(
                new MetricSample(MetricType.HEAP_MAX_BYTES, maxBytes, now++),
                new MetricSample(MetricType.HEAP_USED_BYTES, usedBytes, now++)
        );

        // Long GC pause of 180 ms
        GcPauseEvent pause = new GcPauseEvent(now, 180.0, "G1 Young", "G1 Evacuation Pause");
        ProfilingReport report = new ProfilingReport(
                "rec-2",
                "GC Test",
                now - 10000L,
                now,
                10000L,
                500,
                List.of(),
                List.of(pause),
                180.0,
                Map.of()
        );

        AnalysisContext context = new AnalysisContext(
                TelemetryWindowSummary.fromSamples(samples),
                report,
                List.of(),
                now
        );

        MemoryPressureAndGcRule rule = new MemoryPressureAndGcRule();
        Optional<DiagnosticFinding> findingOpt = rule.evaluate(context);

        assertTrue(findingOpt.isPresent());
        DiagnosticFinding finding = findingOpt.get();
        assertEquals(MemoryPressureAndGcRule.RULE_ID, finding.id());
        assertTrue(finding.severity() == Severity.HIGH || finding.severity() == Severity.CRITICAL);
        assertEquals(Confidence.HIGH, finding.confidence());
        assertTrue(finding.title().contains("Garbage Collection"));
    }

    @Test
    void testModHotspotDominanceRule() {
        MethodRef method = new MethodRef("appeng.me.cluster.implementations.CraftingCPUCluster", "update", "()V", 98);
        ExecutionHotspot hotspot = new ExecutionHotspot(method, 280, 28.0, "appliedenergistics2", true);

        long now = 1000L;
        ProfilingReport report = new ProfilingReport(
                "rec-3",
                "AE2 Hotspot Test",
                now - 15000L,
                now,
                15000L,
                1000,
                List.of(hotspot),
                List.of(),
                0.0,
                Map.of("appliedenergistics2", 280L)
        );

        AnalysisContext context = new AnalysisContext(
                TelemetryWindowSummary.EMPTY,
                report,
                List.of(new ModInfo("appliedenergistics2", "Applied Energistics 2", "15.0.0")),
                now
        );

        ModHotspotDominanceRule rule = new ModHotspotDominanceRule();
        Optional<DiagnosticFinding> findingOpt = rule.evaluate(context);

        assertTrue(findingOpt.isPresent());
        DiagnosticFinding finding = findingOpt.get();
        assertEquals("appliedenergistics2", finding.suspectedModId());
        assertEquals(Severity.HIGH, finding.severity());
        assertEquals(Confidence.HIGH, finding.confidence());
        assertTrue(finding.title().contains("Applied Energistics 2"));
    }

    @Test
    void testWorldGenQueueSaturationRule() {
        List<MetricSample> samples = new ArrayList<>();
        long now = 1000L;
        for (int i = 0; i < 5; i++) {
            samples.add(new MetricSample(MetricType.TICK_TIME_MS, 58.0, now++));
        }
        samples.add(new MetricSample(MetricType.CHUNK_PENDING_TASKS, 65, now++));
        samples.add(new MetricSample(MetricType.CHUNK_GEN_COUNT, 22, now++));
        samples.add(new MetricSample(MetricType.CHUNK_LOAD_COUNT, 5, now++));

        AnalysisContext context = new AnalysisContext(
                TelemetryWindowSummary.fromSamples(samples),
                null,
                List.of(),
                now
        );

        com.modlens.core.diagnostic.rule.WorldGenAndChunkRule rule = new com.modlens.core.diagnostic.rule.WorldGenAndChunkRule();
        Optional<DiagnosticFinding> findingOpt = rule.evaluate(context);

        assertTrue(findingOpt.isPresent());
        DiagnosticFinding finding = findingOpt.get();
        assertEquals(com.modlens.core.model.DiagnosticCategory.WORLD_GEN, finding.category());
        assertEquals(Severity.HIGH, finding.severity());
        assertEquals(Confidence.MEDIUM, finding.confidence());
        assertTrue(finding.title().contains("Queue Saturation"));
        assertFalse(finding.evidence().isEmpty());
    }

    @Test
    void testChunkSaveDiskOverheadRule() {
        List<MetricSample> samples = new ArrayList<>();
        long now = 1000L;
        for (int i = 0; i < 5; i++) {
            samples.add(new MetricSample(MetricType.TICK_TIME_MS, 54.0, now++));
        }
        samples.add(new MetricSample(MetricType.CHUNK_SAVE_COUNT, 45, now++));

        AnalysisContext context = new AnalysisContext(
                TelemetryWindowSummary.fromSamples(samples),
                null,
                List.of(),
                now
        );

        com.modlens.core.diagnostic.rule.WorldGenAndChunkRule rule = new com.modlens.core.diagnostic.rule.WorldGenAndChunkRule();
        Optional<DiagnosticFinding> findingOpt = rule.evaluate(context);

        assertTrue(findingOpt.isPresent());
        DiagnosticFinding finding = findingOpt.get();
        assertEquals(com.modlens.core.model.DiagnosticCategory.WORLD_GEN, finding.category());
        assertEquals(Severity.MEDIUM, finding.severity());
        assertEquals(Confidence.MEDIUM, finding.confidence());
        assertTrue(finding.title().contains("Disk I/O Overhead"));
    }

    @Test
    void testStartupDelayRuleWithSlowMod() {
        long now = 1000L;
        com.modlens.core.startup.ModStartupContribution slowMod =
                new com.modlens.core.startup.ModStartupContribution("heavyassets", "Heavy Assets Mod", 450, 32.0, "heavyassets.Loader.init()");

        com.modlens.core.startup.StartupReport report = new com.modlens.core.startup.StartupReport(
                now - 48000L,
                now,
                48000L,
                List.of(),
                List.of(slowMod)
        );

        AnalysisContext context = new AnalysisContext(
                TelemetryWindowSummary.EMPTY,
                null,
                report,
                List.of(new ModInfo("heavyassets", "Heavy Assets Mod", "1.0.0")),
                now
        );

        com.modlens.core.diagnostic.rule.StartupDelayRule rule = new com.modlens.core.diagnostic.rule.StartupDelayRule();
        Optional<DiagnosticFinding> findingOpt = rule.evaluate(context);

        assertTrue(findingOpt.isPresent());
        DiagnosticFinding finding = findingOpt.get();
        assertEquals(com.modlens.core.model.DiagnosticCategory.STARTUP, finding.category());
        assertEquals(Severity.HIGH, finding.severity());
        assertEquals("heavyassets", finding.suspectedModId());
        assertTrue(finding.title().contains("heavyassets"));
        assertFalse(finding.evidence().isEmpty());
    }

    @Test
    void testHealthySessionProducesZeroFindings() {
        List<MetricSample> samples = new ArrayList<>();
        long now = 1000L;
        // Perfect healthy metrics: 18ms MSPT, 90 FPS, 50% heap
        for (int i = 0; i < 10; i++) {
            samples.add(new MetricSample(MetricType.TICK_TIME_MS, 18.0, now++));
            samples.add(new MetricSample(MetricType.FPS, 90.0, now++));
        }
        samples.add(new MetricSample(MetricType.HEAP_MAX_BYTES, 4L * 1024 * 1024 * 1024, now++));
        samples.add(new MetricSample(MetricType.HEAP_USED_BYTES, 2L * 1024 * 1024 * 1024, now++));

        AnalysisContext context = new AnalysisContext(
                TelemetryWindowSummary.fromSamples(samples),
                null,
                List.of(),
                now
        );

        DiagnosticEngine engine = DiagnosticEngine.createDefault();
        List<DiagnosticFinding> findings = engine.analyze(context);

        assertTrue(findings.isEmpty(), "Healthy session should not produce any false-positive findings");
    }
}
