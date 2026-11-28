package com.modlens.desktop.export;

import com.modlens.core.benchmark.BenchmarkResult;
import com.modlens.core.diagnostic.engine.TelemetryWindowSummary;
import com.modlens.core.model.DiagnosticEvidence;
import com.modlens.core.model.DiagnosticFinding;
import com.modlens.core.model.EnvironmentInfo;
import com.modlens.core.profiler.model.ExecutionHotspot;
import com.modlens.core.profiler.model.ProfilingReport;
import com.modlens.core.startup.ModStartupContribution;
import com.modlens.core.startup.StartupPhaseTiming;
import com.modlens.core.startup.StartupReport;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Generates standalone, self-contained HTML and Markdown performance diagnostic reports.
 */
public class ReportExporter {

    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    public static void exportToHtml(SessionReportData data, Path outputPath) throws IOException {
        String html = buildHtmlString(data);
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }
        Files.writeString(outputPath, html, StandardCharsets.UTF_8);
    }

    public static void exportToMarkdown(SessionReportData data, Path outputPath) throws IOException {
        String md = buildMarkdownString(data);
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }
        Files.writeString(outputPath, md, StandardCharsets.UTF_8);
    }

    public static String buildMarkdownString(SessionReportData data) {
        StringBuilder sb = new StringBuilder();
        String dateStr = DATE_FORMATTER.format(Instant.ofEpochMilli(data.exportTimestampEpochMs()));

        sb.append("# Modlens Diagnostic & Performance Report\n\n");
        sb.append("**Generated:** ").append(dateStr).append("  \n");

        EnvironmentInfo env = data.environmentInfo();
        if (env != null) {
            sb.append("**Minecraft Version:** ").append(env.minecraftVersion()).append("  \n");
            sb.append("**Loader:** ").append(env.loaderName()).append(" ").append(env.loaderVersion()).append("  \n");
            sb.append("**Installed Mods:** ").append(env.installedMods().size()).append("  \n");
        }

        TelemetryWindowSummary summary = data.telemetrySummary();
        if (summary != null && summary.tickSampleCount() > 0) {
            sb.append("\n## Performance Summary\n\n");
            sb.append("| Metric | Measured | Target / Notes |\n");
            sb.append("| :--- | :--- | :--- |\n");
            sb.append(String.format("| **Server MSPT** | **%.1f ms** (p95: %.1f ms) | Target: < 50.0 ms (20 TPS) |\n", summary.avgMspt(), summary.p95Mspt()));
            sb.append(String.format("| **Client FPS** | **%.0f FPS** (5th percentile of sampled FPS: %.0f FPS) | Client Smoothness |\n", summary.avgFps(), summary.p5Fps()));
            sb.append(String.format("| **JVM Heap** | **%.1f%%** (Peak: %d MB) | Out of %d MB |\n", summary.heapUtilizationPercent(), summary.maxHeapUsedBytes() / (1024 * 1024), summary.latestHeapMaxBytes() / (1024 * 1024)));
            sb.append(String.format("| **Loaded Chunks** | **%d** | Active Chunks |\n", summary.latestLoadedChunks()));
        }

        StartupReport startup = data.startupReport();
        if (startup != null) {
            sb.append("\n## Startup & Loading Diagnostics\n\n");
            sb.append(String.format("- **Total Boot Duration:** **%.1f seconds**\n", startup.totalBootDurationMs() / 1000.0));
            startup.getSlowestMod().ifPresent(mod ->
                    sb.append(String.format("- **Slowest Mod:** %s (`%s`) — %.1f%% of Boot CPU\n", mod.displayName(), mod.modId(), mod.cpuPercentOfBoot())));

            sb.append("\n### Lifecycle Phases\n\n");
            sb.append("| Phase | Duration | Share |\n");
            sb.append("| :--- | :--- | :--- |\n");
            for (StartupPhaseTiming p : startup.phases()) {
                double pct = startup.totalBootDurationMs() > 0 ? (p.durationMs() / (double) startup.totalBootDurationMs()) * 100.0 : 0.0;
                sb.append(String.format("| %s | %.2f s | %.1f%% |\n", p.phase().getDisplayName(), p.durationMs() / 1000.0, pct));
            }
        }

        if (!data.findings().isEmpty()) {
            sb.append("\n## Diagnostic Findings & Recommendations\n\n");
            for (DiagnosticFinding finding : data.findings()) {
                sb.append("### [").append(finding.severity()).append("] ").append(finding.title()).append("\n\n");
                sb.append("**Category:** ").append(finding.category().getDisplayName());
                sb.append(" | **Confidence:** ").append(finding.confidence()).append("\n\n");
                sb.append("**Explanation:** ").append(finding.explanation()).append("\n\n");

                if (!finding.evidence().isEmpty()) {
                    sb.append("**Evidence:**\n");
                    for (DiagnosticEvidence ev : finding.evidence()) {
                        sb.append(String.format("- **%s:** `%s` *(%s)*\n", ev.label(), ev.value(), ev.context()));
                    }
                    sb.append("\n");
                }

                sb.append("**Recommended Action:** ").append(finding.recommendation().action()).append("\n\n");
                if (finding.recommendation().verificationStep() != null && !finding.recommendation().verificationStep().isEmpty()) {
                    sb.append("**Verification:** ").append(finding.recommendation().verificationStep()).append("\n\n");
                }
            }
        }

        if (!data.benchmarks().isEmpty()) {
            sb.append("\n## Repeatable Benchmarks\n\n");
            sb.append("| Run ID | Name | Scenario | Avg FPS | 1% Low | Avg MSPT | p95 MSPT | p99 frame ms | New chunks |\n");
            sb.append("| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n");
            for (BenchmarkResult b : data.benchmarks()) {
                sb.append(String.format("| #%s | %s | %s | %.1f | %.1f | %.1f ms | %.1f ms | %s | %s |\n",
                        b.benchmarkId(), b.testName(), b.scenario().name(), b.avgFps(), b.p1LowFps(), b.avgMspt(), b.p95Mspt(),
                        b.evidence() == null || b.renderFrameCount() < 100 ? "N/A" : String.format("%.2f", b.evidence().p99FrameMs()),
                        b.evidence() == null || b.serverTickCount() == 0 ? "N/A" : b.generatedChunks()));
            }
        }

        sb.append("\n---\n*Report generated by Modlens Studio — Local-First Minecraft Performance Architecture.*\n");
        return sb.toString();
    }

    public static String buildHtmlString(SessionReportData data) {
        String dateStr = DATE_FORMATTER.format(Instant.ofEpochMilli(data.exportTimestampEpochMs()));
        EnvironmentInfo env = data.environmentInfo();
        TelemetryWindowSummary summary = data.telemetrySummary();
        StartupReport startup = data.startupReport();

        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n");
        html.append("<meta charset=\"UTF-8\">\n<title>Modlens Diagnostic Report</title>\n");
        html.append("<style>\n");
        html.append("  body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif; background: #0d1117; color: #c9d1d9; margin: 0; padding: 24px; }\n");
        html.append("  .container { max-width: 1000px; margin: 0 auto; }\n");
        html.append("  h1, h2, h3 { color: #58a6ff; margin-top: 24px; }\n");
        html.append("  .header { border-bottom: 1px solid #30363d; padding-bottom: 16px; margin-bottom: 24px; }\n");
        html.append("  .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(200px, 1fr)); gap: 12px; margin: 16px 0; }\n");
        html.append("  .card { background: #161b22; border: 1px solid #30363d; border-radius: 6px; padding: 14px; }\n");
        html.append("  .card-title { font-size: 11px; color: #8b949e; text-transform: uppercase; font-weight: bold; }\n");
        html.append("  .card-value { font-size: 22px; font-weight: bold; color: #58a6ff; margin: 6px 0; }\n");
        html.append("  .card-sub { font-size: 11px; color: #8b949e; }\n");
        html.append("  table { width: 100%; border-collapse: collapse; margin: 12px 0; background: #161b22; border-radius: 6px; overflow: hidden; }\n");
        html.append("  th, td { padding: 10px 14px; text-align: left; border-bottom: 1px solid #21262d; font-size: 13px; }\n");
        html.append("  th { background: #21262d; color: #8b949e; font-weight: 600; text-transform: uppercase; font-size: 11px; }\n");
        html.append("  .badge { display: inline-block; padding: 2px 8px; border-radius: 12px; font-size: 11px; font-weight: bold; }\n");
        html.append("  .badge-CRITICAL { background: #da3633; color: #fff; }\n");
        html.append("  .badge-HIGH { background: #d29922; color: #fff; }\n");
        html.append("  .badge-MEDIUM { background: #1f6feb; color: #fff; }\n");
        html.append("  .badge-LOW { background: #238636; color: #fff; }\n");
        html.append("  .badge-INFO { background: #8b949e; color: #fff; }\n");
        html.append("  .finding-card { background: #161b22; border: 1px solid #30363d; border-radius: 6px; padding: 16px; margin-bottom: 16px; }\n");
        html.append("  .action-box { background: #21262d; border-left: 4px solid #58a6ff; padding: 10px 14px; margin-top: 10px; border-radius: 0 4px 4px 0; }\n");
        html.append("</style>\n</head>\n<body>\n<div class=\"container\">\n");

        html.append("<div class=\"header\">\n");
        html.append("  <h1>Modlens Performance & Diagnostic Report</h1>\n");
        html.append("  <p style=\"color: #8b949e;\">Generated: ").append(dateStr);
        if (env != null) {
            html.append(" | Minecraft ").append(env.minecraftVersion()).append(" (").append(env.loaderName()).append(" ").append(env.loaderVersion()).append(")");
            html.append(" | ").append(env.installedMods().size()).append(" Installed Mods");
        }
        html.append("</p>\n</div>\n");

        if (summary != null && summary.tickSampleCount() > 0) {
            html.append("<h2>Performance Summary</h2>\n<div class=\"grid\">\n");
            html.append(String.format("  <div class=\"card\"><div class=\"card-title\">SERVER MSPT</div><div class=\"card-value\">%.1f ms</div><div class=\"card-sub\">p95: %.1f ms (Target: &lt;50ms)</div></div>\n", summary.avgMspt(), summary.p95Mspt()));
            html.append(String.format("  <div class=\"card\"><div class=\"card-title\">CLIENT FPS</div><div class=\"card-value\">%.0f FPS</div><div class=\"card-sub\">5th percentile of sampled FPS: %.0f FPS</div></div>\n", summary.avgFps(), summary.p5Fps()));
            html.append(String.format("  <div class=\"card\"><div class=\"card-title\">JVM HEAP UTILIZATION</div><div class=\"card-value\">%.1f%%</div><div class=\"card-sub\">Peak: %d MB / %d MB</div></div>\n", summary.heapUtilizationPercent(), summary.maxHeapUsedBytes() / (1024 * 1024), summary.latestHeapMaxBytes() / (1024 * 1024)));
            html.append(String.format("  <div class=\"card\"><div class=\"card-title\">LOADED CHUNKS</div><div class=\"card-value\">%d</div><div class=\"card-sub\">Active Chunks in Level</div></div>\n", summary.latestLoadedChunks()));
            html.append("</div>\n");
        }

        if (startup != null) {
            html.append("<h2>Startup & Loading Breakdown</h2>\n<div class=\"grid\">\n");
            html.append(String.format("  <div class=\"card\"><div class=\"card-title\">TOTAL BOOT TIME</div><div class=\"card-value\">%.1f s</div><div class=\"card-sub\">Process spawn to Main Menu</div></div>\n", startup.totalBootDurationMs() / 1000.0));
            String slowestMod = startup.getSlowestMod().map(m -> m.displayName() + " (" + String.format("%.1f%%", m.cpuPercentOfBoot()) + ")").orElse("None");
            html.append(String.format("  <div class=\"card\"><div class=\"card-title\">SLOWEST STARTUP MOD</div><div class=\"card-value\" style=\"font-size: 16px;\">%s</div><div class=\"card-sub\">Highest boot CPU share</div></div>\n", slowestMod));
            html.append("</div>\n");

            html.append("<table>\n<thead><tr><th>Phase</th><th>Duration</th><th>Share</th><th>Description</th></tr></thead>\n<tbody>\n");
            for (StartupPhaseTiming p : startup.phases()) {
                double pct = startup.totalBootDurationMs() > 0 ? (p.durationMs() / (double) startup.totalBootDurationMs()) * 100.0 : 0.0;
                html.append(String.format("<tr><td><strong>%s</strong></td><td>%.2f s</td><td>%.1f%%</td><td style=\"color:#8b949e;\">%s</td></tr>\n",
                        p.phase().getDisplayName(), p.durationMs() / 1000.0, pct, p.phase().getDescription()));
            }
            html.append("</tbody></table>\n");
        }

        if (!data.findings().isEmpty()) {
            html.append("<h2>Diagnostic Findings & Recommendations (").append(data.findings().size()).append(")</h2>\n");
            for (DiagnosticFinding finding : data.findings()) {
                html.append("<div class=\"finding-card\">\n");
                html.append("  <div style=\"display: flex; justify-content: space-between; align-items: center;\">\n");
                html.append("    <h3 style=\"margin: 0; color: #fff;\">").append(finding.title()).append("</h3>\n");
                html.append(String.format("    <span class=\"badge badge-%s\">%s</span>\n", finding.severity(), finding.severity()));
                html.append("  </div>\n");
                html.append("  <p style=\"color: #8b949e; font-size: 12px; margin: 4px 0 12px 0;\">Category: ").append(finding.category().getDisplayName()).append(" | Confidence: ").append(finding.confidence()).append("</p>\n");
                html.append("  <p>").append(finding.explanation()).append("</p>\n");

                if (!finding.evidence().isEmpty()) {
                    html.append("  <table><thead><tr><th>Evidence</th><th>Measured Value</th><th>Threshold / Context</th></tr></thead><tbody>\n");
                    for (DiagnosticEvidence ev : finding.evidence()) {
                        html.append(String.format("<tr><td>%s</td><td><strong>%s</strong></td><td style=\"color:#8b949e;\">%s</td></tr>\n", ev.label(), ev.value(), ev.context()));
                    }
                    html.append("  </tbody></table>\n");
                }

                html.append("  <div class=\"action-box\">\n");
                html.append("    <strong>Recommended Action:</strong> ").append(finding.recommendation().action()).append("\n");
                html.append("  </div>\n");
                html.append("</div>\n");
            }
        }

        if (!data.benchmarks().isEmpty()) {
            html.append("<h2>Repeatable Benchmark History</h2>\n");
            html.append("<table><thead><tr><th>ID</th><th>Name</th><th>Scenario</th><th>Avg FPS</th><th>1% Low</th><th>Avg MSPT</th><th>p95 MSPT</th><th>p99 frame ms</th><th>New chunks</th></tr></thead><tbody>\n");
            for (BenchmarkResult b : data.benchmarks()) {
                html.append(String.format("<tr><td>#%s</td><td><strong>%s</strong></td><td>%s</td><td>%.1f</td><td>%.1f</td><td>%.1f ms</td><td>%.1f ms</td><td>%s</td><td>%s</td></tr>\n",
                        b.benchmarkId(), b.testName(), b.scenario().name(), b.avgFps(), b.p1LowFps(), b.avgMspt(), b.p95Mspt(),
                        b.evidence() == null || b.renderFrameCount() < 100 ? "N/A" : String.format("%.2f", b.evidence().p99FrameMs()),
                        b.evidence() == null || b.serverTickCount() == 0 ? "N/A" : b.generatedChunks()));
            }
            html.append("</tbody></table>\n");
        }

        html.append("<div style=\"text-align: center; margin-top: 40px; color: #8b949e; font-size: 12px;\">\n");
        html.append("  <p>Report generated by Modlens Performance Studio — Local-First Diagnostic Architecture</p>\n");
        html.append("</div>\n</div>\n</body>\n</html>\n");

        return html.toString();
    }
}
