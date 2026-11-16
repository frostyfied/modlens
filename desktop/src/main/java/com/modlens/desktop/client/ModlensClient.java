package com.modlens.desktop.client;

import com.modlens.core.model.TelemetryBatch;
import com.modlens.core.protocol.HandshakePayload;
import com.modlens.core.protocol.JsonCodec;
import com.modlens.core.protocol.MessageType;
import com.modlens.core.protocol.ProtocolMessage;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;

import java.net.URI;
import java.util.Objects;

/**
 * WebSocket client that connects to the running Minecraft instance and streams telemetry.
 */
public class ModlensClient extends WebSocketClient {

    private final String authToken;
    private final ModlensClientListener listener;
    private volatile boolean authenticated = false;

    public ModlensClient(URI serverUri, String authToken, ModlensClientListener listener) {
        super(serverUri);
        this.authToken = Objects.requireNonNull(authToken, "authToken cannot be null");
        this.listener = Objects.requireNonNull(listener, "listener cannot be null");
    }

    @Override
    public void onOpen(ServerHandshake handshakedata) {
        listener.onConnected();

        // Send authentication handshake
        HandshakePayload payload = HandshakePayload.forClient(authToken, "Modlens-Desktop");
        ProtocolMessage handshakeMessage = ProtocolMessage.create(
                MessageType.HANDSHAKE,
                "desktop-init",
                JsonCodec.toJson(payload)
        );
        send(JsonCodec.toJson(handshakeMessage));
    }

    @Override
    public void onMessage(String message) {
        try {
            ProtocolMessage protoMsg = JsonCodec.fromJson(message, ProtocolMessage.class);

            if (protoMsg.type() == MessageType.HANDSHAKE_ACK) {
                HandshakePayload ackPayload = JsonCodec.fromJson(protoMsg.payloadJson(), HandshakePayload.class);
                this.authenticated = true;
                listener.onHandshakeAuthenticated(ackPayload.environmentInfo());
            } else if (protoMsg.type() == MessageType.TELEMETRY_BATCH) {
                TelemetryBatch batch = JsonCodec.fromJson(protoMsg.payloadJson(), TelemetryBatch.class);
                listener.onTelemetryBatchReceived(batch);
            } else if (protoMsg.type() == MessageType.RECORDING_STATUS) {
                com.modlens.core.protocol.RecordingStatusPayload status =
                        JsonCodec.fromJson(protoMsg.payloadJson(), com.modlens.core.protocol.RecordingStatusPayload.class);
                listener.onRecordingStatusChanged(status);
            } else if (protoMsg.type() == MessageType.PROFILING_REPORT) {
                com.modlens.core.profiler.model.ProfilingReport report =
                        JsonCodec.fromJson(protoMsg.payloadJson(), com.modlens.core.profiler.model.ProfilingReport.class);
                listener.onProfilingReportReceived(report);
            } else if (protoMsg.type() == MessageType.STARTUP_REPORT) {
                com.modlens.core.startup.StartupReport report =
                        JsonCodec.fromJson(protoMsg.payloadJson(), com.modlens.core.startup.StartupReport.class);
                listener.onStartupReportReceived(report);
            } else if (protoMsg.type() == MessageType.BENCHMARK_PROGRESS) {
                com.modlens.core.benchmark.BenchmarkProgressPayload progress =
                        JsonCodec.fromJson(protoMsg.payloadJson(), com.modlens.core.benchmark.BenchmarkProgressPayload.class);
                listener.onBenchmarkProgress(progress);
            } else if (protoMsg.type() == MessageType.BENCHMARK_RESULT) {
                com.modlens.core.benchmark.BenchmarkResult result =
                        JsonCodec.fromJson(protoMsg.payloadJson(), com.modlens.core.benchmark.BenchmarkResult.class);
                listener.onBenchmarkResult(result);
            }
        } catch (Exception e) {
            listener.onError(e);
        }
    }

    @Override
    public void onClose(int code, String reason, boolean remote) {
        this.authenticated = false;
        listener.onDisconnected(code, reason, remote);
    }

    @Override
    public void onError(Exception ex) {
        listener.onError(ex);
    }

    public void startRecording(String recordingName, int samplePeriodMs) {
        if (!isOpen() || !authenticated) return;
        com.modlens.core.protocol.RecordingControlPayload payload =
                new com.modlens.core.protocol.RecordingControlPayload(null, recordingName, samplePeriodMs);
        ProtocolMessage msg = ProtocolMessage.create(
                MessageType.START_RECORDING,
                "desktop-ctl",
                JsonCodec.toJson(payload)
        );
        send(JsonCodec.toJson(msg));
    }

    public void stopRecording() {
        if (!isOpen() || !authenticated) return;
        ProtocolMessage msg = ProtocolMessage.create(
                MessageType.STOP_RECORDING,
                "desktop-ctl",
                "{}"
        );
        send(JsonCodec.toJson(msg));
    }

    public void startBenchmark(com.modlens.core.benchmark.BenchmarkConfig config) {
        if (!isOpen() || !authenticated) return;
        ProtocolMessage msg = ProtocolMessage.create(
                MessageType.START_BENCHMARK,
                "desktop-ctl",
                JsonCodec.toJson(config)
        );
        send(JsonCodec.toJson(msg));
    }

    public void cancelBenchmark() {
        if (!isOpen() || !authenticated) return;
        ProtocolMessage msg = ProtocolMessage.create(
                MessageType.CANCEL_BENCHMARK,
                "desktop-ctl",
                "{}"
        );
        send(JsonCodec.toJson(msg));
    }

    public boolean isAuthenticated() {
        return authenticated;
    }
}
