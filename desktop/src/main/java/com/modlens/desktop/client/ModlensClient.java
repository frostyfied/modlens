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

    public boolean isAuthenticated() {
        return authenticated;
    }
}
