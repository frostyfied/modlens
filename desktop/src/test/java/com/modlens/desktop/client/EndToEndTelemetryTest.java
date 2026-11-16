package com.modlens.desktop.client;

import com.modlens.core.model.EnvironmentInfo;
import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;
import com.modlens.core.model.ModInfo;
import com.modlens.core.model.TelemetryBatch;
import com.modlens.core.protocol.JsonCodec;
import com.modlens.core.protocol.MessageType;
import com.modlens.core.protocol.ProtocolMessage;
import com.modlens.neoforge.ipc.ModlensLocalServer;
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
    @DisplayName("Should establish local authenticated connection and stream telemetry end-to-end")
    void shouldStreamTelemetryEndToEnd(@TempDir Path tempDir) throws Exception {
        // 1. Prepare environment metadata with detected mods
        List<ModInfo> mods = List.of(
                new ModInfo("minecraft", "Minecraft", "1.21.1"),
                new ModInfo("modlens", "Modlens", "0.1.0-alpha")
        );
        EnvironmentInfo serverEnv = new EnvironmentInfo(
                "1.21.1", "NeoForge", "21.1.266", "0.1.0-alpha", "21.0.10", "Windows", mods
        );

        // 2. Start local IPC server
        ModlensLocalServer server = new ModlensLocalServer(tempDir, serverEnv);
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
                public void onError(Throwable throwable) {
                    authFuture.completeExceptionally(throwable);
                    telemetryFuture.completeExceptionally(throwable);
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

            client.close();
        } finally {
            server.shutdown();
        }
    }
}
