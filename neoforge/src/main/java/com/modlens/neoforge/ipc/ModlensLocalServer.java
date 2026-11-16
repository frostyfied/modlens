package com.modlens.neoforge.ipc;

import org.slf4j.LoggerFactory;
import com.modlens.core.model.EnvironmentInfo;
import com.modlens.core.protocol.HandshakePayload;
import com.modlens.core.protocol.JsonCodec;
import com.modlens.core.protocol.MessageType;
import com.modlens.core.protocol.ProtocolMessage;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.slf4j.Logger;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Embedded authenticated WebSocket server bound strictly to localhost (127.0.0.1).
 * <p>
 * Provides an IPC bridge between the running Minecraft NeoForge process and desktop tools.
 */
public class ModlensLocalServer extends WebSocketServer {

    private static final Logger LOGGER = LoggerFactory.getLogger(ModlensLocalServer.class);

    private final String sessionId;
    private final String authToken;
    private final EnvironmentInfo environmentInfo;
    private final Path sessionFilePath;

    // Set of WebSocket connections that have completed handshake authentication
    private final Set<WebSocket> authenticatedClients = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private volatile boolean isRunning = false;
    private com.modlens.neoforge.profiler.JfrController jfrController;
    private com.modlens.neoforge.startup.StartupTracker startupTracker;
    private com.modlens.neoforge.benchmark.BenchmarkRunner benchmarkRunner;

    public void setJfrController(com.modlens.neoforge.profiler.JfrController jfrController) {
        this.jfrController = jfrController;
    }

    public void setStartupTracker(com.modlens.neoforge.startup.StartupTracker startupTracker) {
        this.startupTracker = startupTracker;
    }

    public void setBenchmarkRunner(com.modlens.neoforge.benchmark.BenchmarkRunner benchmarkRunner) {
        this.benchmarkRunner = benchmarkRunner;
    }

    public ModlensLocalServer(Path gameDir, EnvironmentInfo environmentInfo) {
        // Port 0 selects any free ephemeral port
        super(new InetSocketAddress("127.0.0.1", 0));
        this.sessionId = UUID.randomUUID().toString();
        this.authToken = UUID.randomUUID().toString();
        this.environmentInfo = Objects.requireNonNull(environmentInfo, "environmentInfo cannot be null");
        this.sessionFilePath = gameDir.resolve("modlens-session.json");
        setReuseAddr(true);
    }

    @Override
    public void onStart() {
        this.isRunning = true;
        int port = getPort();
        LOGGER.info("[Modlens-IPC] Localhost server listening on port {}", port);
        writeSessionDiscoveryFile(port);
    }

    @Override
    public void onOpen(WebSocket conn, ClientHandshake handshake) {
        String remoteHost = conn.getRemoteSocketAddress() != null
                ? conn.getRemoteSocketAddress().getAddress().getHostAddress()
                : "unknown";

        // Security check: Reject non-loopback connections
        if (!"127.0.0.1".equals(remoteHost) && !"0:0:0:0:0:0:0:1".equals(remoteHost)) {
            LOGGER.warn("[Modlens-IPC] Rejected non-loopback connection attempt from {}", remoteHost);
            conn.close(1008, "Only localhost connections allowed");
            return;
        }

        LOGGER.debug("[Modlens-IPC] Connection opened from {}. Awaiting authentication handshake...", remoteHost);
    }

    @Override
    public void onClose(WebSocket conn, int code, String reason, boolean remote) {
        authenticatedClients.remove(conn);
        LOGGER.debug("[Modlens-IPC] Connection closed: code={}, reason={}, remote={}", code, reason, remote);
    }

    @Override
    public void onMessage(WebSocket conn, String message) {
        try {
            ProtocolMessage protoMsg = JsonCodec.fromJson(message, ProtocolMessage.class);

            if (protoMsg.type() == MessageType.HANDSHAKE) {
                HandshakePayload payload = JsonCodec.fromJson(protoMsg.payloadJson(), HandshakePayload.class);
                if (authToken.equals(payload.token())) {
                    authenticatedClients.add(conn);
                    LOGGER.info("[Modlens-IPC] Client '{}' successfully authenticated", payload.clientName());

                    // Send handshake acknowledgment with environment info
                    HandshakePayload ackPayload = HandshakePayload.forServerAck(authToken, environmentInfo);
                    ProtocolMessage ackMsg = ProtocolMessage.create(
                            MessageType.HANDSHAKE_ACK,
                            sessionId,
                            JsonCodec.toJson(ackPayload)
                    );
                    conn.send(JsonCodec.toJson(ackMsg));

                    // Send cached startup report if already completed
                    if (startupTracker != null && startupTracker.getCachedReport().isPresent()) {
                        ProtocolMessage startupMsg = ProtocolMessage.create(
                                MessageType.STARTUP_REPORT,
                                sessionId,
                                JsonCodec.toJson(startupTracker.getCachedReport().get())
                        );
                        conn.send(JsonCodec.toJson(startupMsg));
                    }
                } else {
                    LOGGER.warn("[Modlens-IPC] Client failed handshake authentication: Invalid token");
                    conn.close(1008, "Invalid authentication token");
                }
            } else if (authenticatedClients.contains(conn)) {
                handleAuthenticatedMessage(conn, protoMsg);
            } else {
                conn.close(1008, "Must authenticate before sending messages");
            }
        } catch (Exception e) {
            LOGGER.error("[Modlens-IPC] Error handling incoming message", e);
        }
    }

    private void handleAuthenticatedMessage(WebSocket conn, ProtocolMessage msg) {
        if (msg.type() == MessageType.HEARTBEAT) {
            ProtocolMessage echo = ProtocolMessage.create(MessageType.HEARTBEAT, sessionId, "{}");
            conn.send(JsonCodec.toJson(echo));
        } else if (msg.type() == MessageType.START_RECORDING && jfrController != null) {
            com.modlens.core.protocol.RecordingControlPayload payload =
                    JsonCodec.fromJson(msg.payloadJson(), com.modlens.core.protocol.RecordingControlPayload.class);
            jfrController.startRecording(payload.recordingId(), payload.recordingName(), payload.samplePeriodMs());
        } else if (msg.type() == MessageType.STOP_RECORDING && jfrController != null) {
            jfrController.stopRecording();
        } else if (msg.type() == MessageType.RECORDING_STATUS && jfrController != null) {
            ProtocolMessage statusMsg = ProtocolMessage.create(
                    MessageType.RECORDING_STATUS,
                    sessionId,
                    JsonCodec.toJson(jfrController.getStatus())
            );
            conn.send(JsonCodec.toJson(statusMsg));
        } else if (msg.type() == MessageType.START_BENCHMARK && benchmarkRunner != null) {
            com.modlens.core.benchmark.BenchmarkConfig config =
                    JsonCodec.fromJson(msg.payloadJson(), com.modlens.core.benchmark.BenchmarkConfig.class);
            benchmarkRunner.startBenchmark(config);
        } else if (msg.type() == MessageType.CANCEL_BENCHMARK && benchmarkRunner != null) {
            benchmarkRunner.cancelBenchmark();
        }
    }

    @Override
    public void onError(WebSocket conn, Exception ex) {
        LOGGER.error("[Modlens-IPC] WebSocket error", ex);
    }

    /**
     * Broadcasts a protocol message to all authenticated clients.
     * No-op if no clients are connected.
     */
    public void broadcastTelemetry(ProtocolMessage message) {
        if (!isRunning || authenticatedClients.isEmpty()) return;

        String json = JsonCodec.toJson(message);
        for (WebSocket client : authenticatedClients) {
            if (client.isOpen()) {
                client.send(json);
            }
        }
    }

    public void broadcastStartupReport(com.modlens.core.startup.StartupReport report) {
        if (!isRunning || authenticatedClients.isEmpty()) return;

        ProtocolMessage message = ProtocolMessage.create(
                MessageType.STARTUP_REPORT,
                sessionId,
                JsonCodec.toJson(report)
        );
        String json = JsonCodec.toJson(message);
        for (WebSocket client : authenticatedClients) {
            if (client.isOpen()) {
                client.send(json);
            }
        }
    }

    public boolean hasConnectedClients() {
        return !authenticatedClients.isEmpty();
    }

    public String getSessionId() {
        return sessionId;
    }

    public String getAuthToken() {
        return authToken;
    }

    private void writeSessionDiscoveryFile(int port) {
        try {
            Map<String, Object> discoveryData = Map.of(
                    "sessionId", sessionId,
                    "authToken", authToken,
                    "port", port,
                    "minecraftVersion", environmentInfo.minecraftVersion(),
                    "loader", environmentInfo.loaderName(),
                    "pid", ProcessHandle.current().pid(),
                    "startedAtEpochMs", System.currentTimeMillis()
            );
            String json = JsonCodec.toJson(discoveryData);
            Files.writeString(sessionFilePath, json);
            LOGGER.info("[Modlens-IPC] Session discovery file written to {}", sessionFilePath);
        } catch (IOException e) {
            LOGGER.error("[Modlens-IPC] Failed to write session discovery file", e);
        }
    }

    public void shutdown() {
        this.isRunning = false;
        try {
            if (Files.exists(sessionFilePath)) {
                Files.deleteIfExists(sessionFilePath);
                LOGGER.info("[Modlens-IPC] Removed session discovery file {}", sessionFilePath);
            }
        } catch (IOException e) {
            LOGGER.warn("[Modlens-IPC] Could not delete session file on shutdown", e);
        }

        try {
            stop(1000);
            LOGGER.info("[Modlens-IPC] Server stopped successfully");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
