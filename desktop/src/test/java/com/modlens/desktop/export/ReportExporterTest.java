package com.modlens.desktop.export;

import com.modlens.core.benchmark.BenchmarkResult;
import com.modlens.core.benchmark.BenchmarkScenario;
import com.modlens.core.diagnostic.engine.TelemetryWindowSummary;
import com.modlens.core.model.*;
import com.modlens.core.startup.StartupPhase;
import com.modlens.core.startup.StartupPhaseTiming;
import com.modlens.core.startup.StartupReport;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReportExporterTest {

    @Test
    void testHtmlAndMarkdownExport() throws IOException {
        EnvironmentInfo env = EnvironmentInfo.createCurrent("1.21.1", "NeoForge", "21.1.266", "0.1.0", List.of(
                new ModInfo("modlens", "Modlens", "0.1.0")
        ));

        TelemetryWindowSummary summary = new TelemetryWindowSummary(
                10, 22.4, 18.0, 35.0, 28.0, 32.0,
                10, 75.0, 50.0, 90.0, 60.0,
                1024L * 1024 * 1024, 1500L * 1024 * 1024, 4096L * 1024 * 1024, 36.6,
                400, 150, 0, 400, 10, 5, 0,
                1000L, 5000L
        );

        StartupReport startup = new StartupReport(
                1000L, 31000L, 30000L,
                List.of(new StartupPhaseTiming(StartupPhase.MOD_CONSTRUCTION, 1000L, 5000L, 4000L)),
                List.of()
        );

        DiagnosticFinding finding = new DiagnosticFinding(
                "finding-1",
                DiagnosticCategory.SERVER_TICK,
                "Server Lag Warning",
                "High MSPT observed",
                Severity.HIGH,
                Confidence.HIGH,
                "heavy_mod",
                List.of(new DiagnosticEvidence("Tick Duration", "55.0 ms", "Threshold: 50.0 ms")),
                new DiagnosticRecommendation("Tune config", "Reduces entity ticking", "Disable auto-farms and verify", "May impact farm yield"),
                System.currentTimeMillis()
        );

        BenchmarkResult bench = new BenchmarkResult(
                "b1", "Stationary Test", BenchmarkScenario.IDLE_STATIONARY,
                1000L, 30000L, 600, 2400,
                80.0, 60.0, 100.0, 70.0, 65.0, 55.0,
                18.5, 17.0, 22.0, 25.0, 28.0,
                2000L, 1000L, 0, 400,
                "123", "minecraft:overworld", "0, 100, 0", 1, Collections.emptyList()
        );

        SessionReportData data = new SessionReportData(
                env,
                summary,
                startup,
                null,
                List.of(finding),
                List.of(bench),
                System.currentTimeMillis()
        );

        Path tempHtml = Files.createTempFile("modlens-report-", ".html");
        Path tempMd = Files.createTempFile("modlens-report-", ".md");

        try {
            ReportExporter.exportToHtml(data, tempHtml);
            ReportExporter.exportToMarkdown(data, tempMd);

            String html = Files.readString(tempHtml);
            String md = Files.readString(tempMd);

            assertTrue(html.contains("Modlens Performance &amp; Diagnostic Report") || html.contains("Modlens Performance & Diagnostic Report"));
            assertTrue(html.contains("Server Lag Warning"));
            assertTrue(html.contains("75 FPS") || html.contains("75"));

            assertTrue(md.contains("# Modlens Diagnostic & Performance Report"));
            assertTrue(md.contains("Server Lag Warning"));
            assertTrue(md.contains("Stationary Test"));
        } finally {
            Files.deleteIfExists(tempHtml);
            Files.deleteIfExists(tempMd);
        }
    }
}
