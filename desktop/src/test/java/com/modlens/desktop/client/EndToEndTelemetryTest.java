package com.modlens.desktop.client;

import com.modlens.core.model.EnvironmentInfo;
import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;
import com.modlens.core.model.ModInfo;
import com.modlens.core.model.TelemetryBatch;
import com.modlens.core.profiler.model.ProfilingReport;
import com.modlens.core.protocol.JsonCodec;
import com.modlens.core.protocol.MessageType;
import com.modlens.core.protocol.ProtocolMessage;
import com.modlens.core.protocol.RecordingStatusPayload;
import com.modlens.neoforge.ipc.ModlensLocalServer;
import com.modlens.neoforge.profiler.JfrController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class EndToEndTelemetryTest {

    @Test
    @DisplayName("Should establish local authenticated connection, stream telemetry, and control JFR profiling end-to-end")
    void shouldStreamTelemetryAndControlProfiling(@TempDir Path tempDir) throws Exception {
        // 1. Prepare environment metadata with detected mods
        List<ModInfo> mods = List.of(
                new ModInfo("minecraft", "Minecraft", "1.21.1"),
                new ModInfo("modlens", "Modlens", "0.1.0-alpha")
        );
        EnvironmentInfo serverEnv = new EnvironmentInfo(
                "1.21.1", "NeoForge", "21.1.266", "0.1.0-alpha", "21.0.10", "Windows", mods
        );

        // 2. Start local IPC server & JFR Controller
        ModlensLocalServer server = new ModlensLocalServer(tempDir, serverEnv);
        JfrController jfrController = new JfrController(tempDir, server, serverEnv);
        server.setJfrController(jfrController);
        server.start();

        // Wait briefly for server port allocation
        int port = 0;
        for (int i = 0; i < 50; i++) {
            port = server.getPort();
            if (port > 0) break;
            Thread.sleep(20);
        }
        assertTrue(port > 0, "Server port was not allocated");

        try {
            CompletableFuture<EnvironmentInfo> authFuture = new CompletableFuture<>();
            CompletableFuture<TelemetryBatch> telemetryFuture = new CompletableFuture<>();
            CompletableFuture<RecordingStatusPayload> recordingActiveFuture = new CompletableFuture<>();
            CompletableFuture<ProfilingReport> reportFuture = new CompletableFuture<>();
            CompletableFuture<com.modlens.core.startup.StartupReport> startupFuture = new CompletableFuture<>();
            CompletableFuture<com.modlens.core.benchmark.BenchmarkProgressPayload> benchmarkProgressFuture = new CompletableFuture<>();
            CompletableFuture<com.modlens.core.benchmark.BenchmarkResult> benchmarkResultFuture = new CompletableFuture<>();

            // 3. Connect client using server's auth token
            URI serverUri = new URI("ws://127.0.0.1:" + port);
            ModlensClient client = new ModlensClient(serverUri, server.getAuthToken(), new ModlensClientListener() {
                @Override
                public void onConnected() {}

                @Override
                public void onDisconnected(int code, String reason, boolean remote) {}

                @Override
                public void onHandshakeAuthenticated(EnvironmentInfo environmentInfo) {
                    authFuture.complete(environmentInfo);
                }

                @Override
                public void onTelemetryBatchReceived(TelemetryBatch batch) {
                    telemetryFuture.complete(batch);
                }

                @Override
                public void onRecordingStatusChanged(RecordingStatusPayload status) {
                    if (status.isRecording()) {
                        recordingActiveFuture.complete(status);
                    }
                }

                @Override
                public void onProfilingReportReceived(ProfilingReport report) {
                    reportFuture.complete(report);
                }

                @Override
                public void onStartupReportReceived(com.modlens.core.startup.StartupReport report) {
                    startupFuture.complete(report);
                }

                @Override
                public void onBenchmarkProgress(com.modlens.core.benchmark.BenchmarkProgressPayload progress) {
                    benchmarkProgressFuture.complete(progress);
                }

                @Override
                public void onBenchmarkResult(com.modlens.core.benchmark.BenchmarkResult result) {
                    benchmarkResultFuture.complete(result);
                }

                @Override
                public void onError(Throwable throwable) {
                    authFuture.completeExceptionally(throwable);
                    telemetryFuture.completeExceptionally(throwable);
                    reportFuture.completeExceptionally(throwable);
                    startupFuture.completeExceptionally(throwable);
                    benchmarkProgressFuture.completeExceptionally(throwable);
                    benchmarkResultFuture.completeExceptionally(throwable);
                }
            });

            client.connect();

            // 4. Assert handshake authentication succeeded
            EnvironmentInfo receivedEnv = authFuture.get(5, TimeUnit.SECONDS);
            assertNotNull(receivedEnv);
            assertEquals("1.21.1", receivedEnv.minecraftVersion());
            assertEquals("NeoForge", receivedEnv.loaderName());
            assertEquals(2, receivedEnv.installedMods().size());
            assertTrue(client.isAuthenticated());

            // 5. Broadcast a telemetry batch from server
            List<MetricSample> samples = List.of(
                    MetricSample.now(MetricType.TICK_TIME_MS, 15.2),
                    MetricSample.now(MetricType.FPS, 60.0),
                    MetricSample.now(MetricType.LOADED_CHUNKS, 441)
            );
            TelemetryBatch batch = new TelemetryBatch(server.getSessionId(), System.currentTimeMillis(), serverEnv, samples);
            ProtocolMessage batchMsg = ProtocolMessage.create(
                    MessageType.TELEMETRY_BATCH,
                    server.getSessionId(),
                    JsonCodec.toJson(batch)
            );
            server.broadcastTelemetry(batchMsg);

            // 6. Assert client received and deserialized the telemetry batch
            TelemetryBatch receivedBatch = telemetryFuture.get(5, TimeUnit.SECONDS);
            assertNotNull(receivedBatch);
            assertEquals(3, receivedBatch.samples().size());
            assertEquals(15.2, receivedBatch.samples().get(0).value());
            assertEquals(MetricType.FPS, receivedBatch.samples().get(1).type());

            // 7. Test JFR Profiling start/stop via IPC
            client.startRecording("E2E Test Session", 10);
            RecordingStatusPayload startedStatus = recordingActiveFuture.get(5, TimeUnit.SECONDS);
            assertNotNull(startedStatus);
            assertTrue(startedStatus.isRecording());

            // Run some CPU work while recording
            long dummy = 0;
            for (int i = 0; i < 100_000; i++) dummy += Math.cos(i);
            Thread.sleep(100);

            // Stop recording
            client.stopRecording();

            // 8. Assert profiling report received and parsed
            ProfilingReport report = reportFuture.get(5, TimeUnit.SECONDS);
            assertNotNull(report);
            assertEquals("E2E Test Session", report.recordingName());
            assertNotNull(report.topHotspots());
            assertNotNull(report.samplesByMod());

            // 9. Assert diagnostic engine evaluates session cleanly
            com.modlens.core.diagnostic.engine.TelemetryWindowSummary summary =
                    com.modlens.core.diagnostic.engine.TelemetryWindowSummary.fromSamples(receivedBatch.samples());
            com.modlens.core.diagnostic.engine.AnalysisContext context =
                    new com.modlens.core.diagnostic.engine.AnalysisContext(summary, report, receivedEnv.installedMods(), System.currentTimeMillis());
            com.modlens.core.diagnostic.engine.DiagnosticEngine engine =
                    com.modlens.core.diagnostic.engine.DiagnosticEngine.createDefault();
            List<com.modlens.core.model.DiagnosticFinding> findings = engine.analyze(context);
            assertNotNull(findings);
            // Healthy session (15.2 ms MSPT, 60 FPS) should produce no false positive findings
            assertTrue(findings.isEmpty());

            // 10. Assert startup report broadcast and client reception
            com.modlens.core.startup.StartupReport testStartupReport = new com.modlens.core.startup.StartupReport(
                    1000L,
                    35000L,
                    34000L,
                    List.of(new com.modlens.core.startup.StartupPhaseTiming(
                            com.modlens.core.startup.StartupPhase.MOD_CONSTRUCTION, 1000L, 5000L, 4000L)),
                    List.of(new com.modlens.core.startup.ModStartupContribution(
                            "modlens", "Modlens", 120, 25.0, "com.modlens.ModlensMod.<init>()"))
            );
            server.broadcastStartupReport(testStartupReport);
            com.modlens.core.startup.StartupReport receivedStartupReport = startupFuture.get(5, TimeUnit.SECONDS);
            assertNotNull(receivedStartupReport);
            assertEquals(34000L, receivedStartupReport.totalBootDurationMs());
            assertEquals(1, receivedStartupReport.phases().size());
            assertEquals(1, receivedStartupReport.modContributions().size());

            // 11. Assert benchmark progress and result IPC messaging
            com.modlens.core.benchmark.BenchmarkProgressPayload testProgress = new com.modlens.core.benchmark.BenchmarkProgressPayload(
                    "bench-1",
                    com.modlens.core.benchmark.BenchmarkProgressPayload.BenchmarkState.MEASURING,
                    12, 30, 40.0, 75.0, 18.2
            );
            server.broadcastTelemetry(com.modlens.core.protocol.ProtocolMessage.create(
                    com.modlens.core.protocol.MessageType.BENCHMARK_PROGRESS,
                    server.getSessionId(),
                    com.modlens.core.protocol.JsonCodec.toJson(testProgress)
            ));
            com.modlens.core.benchmark.BenchmarkProgressPayload receivedProgress = benchmarkProgressFuture.get(5, TimeUnit.SECONDS);
            assertNotNull(receivedProgress);
            assertEquals("bench-1", receivedProgress.benchmarkId());
            assertEquals(75.0, receivedProgress.currentFps());

            com.modlens.core.benchmark.BenchmarkResult testBenchResult = new com.modlens.core.benchmark.BenchmarkResult(
                    "bench-1", "Test Flight", com.modlens.core.benchmark.BenchmarkScenario.FLIGHT_WAYPOINT,
                    1000L, 30000L, 600, 2250,
                    75.0, 45.0, 90.0, 60.0, 50.0, 40.0,
                    25.0, 23.0, 35.0, 40.0, 45.0,
                    1800L * 1024 * 1024, 1400L * 1024 * 1024,
                    0, 450,
                    "123456", "minecraft:overworld", "0, 80, 0", 2, List.of("modlens", "neoforge")
            );
            server.broadcastTelemetry(com.modlens.core.protocol.ProtocolMessage.create(
                    com.modlens.core.protocol.MessageType.BENCHMARK_RESULT,
                    server.getSessionId(),
                    com.modlens.core.protocol.JsonCodec.toJson(testBenchResult)
            ));
            com.modlens.core.benchmark.BenchmarkResult receivedBenchResult = benchmarkResultFuture.get(5, TimeUnit.SECONDS);
            assertNotNull(receivedBenchResult);
            assertEquals(75.0, receivedBenchResult.avgFps());
            assertEquals(50.0, receivedBenchResult.p1LowFps());

            client.close();
        } finally {
            jfrController.shutdown();
            server.shutdown();
        }
    }
}
