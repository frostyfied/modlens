package com.modlens.neoforge.telemetry;

import org.slf4j.LoggerFactory;
import com.modlens.core.buffer.TelemetryBuffer;
import com.modlens.core.model.EnvironmentInfo;
import com.modlens.core.model.MetricSample;
import com.modlens.core.model.TelemetryBatch;
import com.modlens.core.protocol.JsonCodec;
import com.modlens.core.protocol.MessageType;
import com.modlens.core.protocol.ProtocolMessage;
import com.modlens.neoforge.collector.JvmPerformanceCollector;
import com.modlens.neoforge.ipc.ModlensLocalServer;
import org.slf4j.Logger;

import java.util.List;
import java.util.Objects;

/**
 * Dedicated background worker thread that drains telemetry from the non-blocking buffer
 * and broadcasts batched messages to connected clients via the local IPC server.
 * <p>
 * Completely decouples network and serialization overhead from Minecraft's main loop.
 */
public class TelemetryWorker implements Runnable {

    private static final Logger LOGGER = LoggerFactory.getLogger(TelemetryWorker.class);
    private static final long BROADCAST_INTERVAL_MS = 500; // 2 Hz updates

    private final TelemetryBuffer buffer;
    private final ModlensLocalServer localServer;
    private final JvmPerformanceCollector jvmCollector;
    private final EnvironmentInfo environmentInfo;

    private volatile boolean running = false;
    private Thread thread;

    public TelemetryWorker(
            TelemetryBuffer buffer,
            ModlensLocalServer localServer,
            JvmPerformanceCollector jvmCollector,
            EnvironmentInfo environmentInfo
    ) {
        this.buffer = Objects.requireNonNull(buffer, "buffer cannot be null");
        this.localServer = Objects.requireNonNull(localServer, "localServer cannot be null");
        this.jvmCollector = Objects.requireNonNull(jvmCollector, "jvmCollector cannot be null");
        this.environmentInfo = Objects.requireNonNull(environmentInfo, "environmentInfo cannot be null");
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(this, "Modlens-Telemetry-Worker");
        thread.setDaemon(true);
        thread.start();
        LOGGER.info("[Modlens] Telemetry worker thread started");
    }

    public synchronized void stop() {
        running = false;
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
        LOGGER.info("[Modlens] Telemetry worker thread stopped");
    }

    @Override
    public void run() {
        while (running && !Thread.currentThread().isInterrupted()) {
            try {
                // Collect periodic JVM metrics
                jvmCollector.collect();

                // Only perform serialization and broadcast if a client is listening
                if (localServer.hasConnectedClients()) {
                    List<MetricSample> samples = buffer.drainAll();
                    if (!samples.isEmpty()) {
                        TelemetryBatch batch = new TelemetryBatch(
                                localServer.getSessionId(),
                                System.currentTimeMillis(),
                                environmentInfo,
                                samples
                        );

                        ProtocolMessage message = ProtocolMessage.create(
                                MessageType.TELEMETRY_BATCH,
                                localServer.getSessionId(),
                                JsonCodec.toJson(batch)
                        );

                        localServer.broadcastTelemetry(message);
                    }
                } else {
                    // No clients connected: drain excess samples to avoid buffer overflow
                    if (buffer.size() > 500) {
                        buffer.drain(buffer.size() - 200);
                    }
                }

                Thread.sleep(BROADCAST_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                LOGGER.error("[Modlens] Error in telemetry broadcast loop", e);
            }
        }
    }
}
