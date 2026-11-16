package com.modlens.core.protocol;

import java.util.Objects;

/**
 * Envelope for all communication between the Minecraft mod and desktop process.
 *
 * @param protocolVersion schema version string (e.g. "1.0")
 * @param type            message type enum
 * @param sessionId       unique session identifier
 * @param timestampEpochMs dispatch timestamp in epoch milliseconds
 * @param payloadJson     raw JSON payload string
 */
public record ProtocolMessage(
        String protocolVersion,
        MessageType type,
        String sessionId,
        long timestampEpochMs,
        String payloadJson
) {
    public static final String CURRENT_PROTOCOL_VERSION = "1.0";

    public ProtocolMessage {
        Objects.requireNonNull(protocolVersion, "protocolVersion cannot be null");
        Objects.requireNonNull(type, "type cannot be null");
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        if (protocolVersion.isBlank()) throw new IllegalArgumentException("protocolVersion cannot be blank");
        if (payloadJson == null) payloadJson = "{}";
    }

    public static ProtocolMessage create(MessageType type, String sessionId, String payloadJson) {
        return new ProtocolMessage(CURRENT_PROTOCOL_VERSION, type, sessionId, System.currentTimeMillis(), payloadJson);
    }
}
