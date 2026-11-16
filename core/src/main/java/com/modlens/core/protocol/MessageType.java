package com.modlens.core.protocol;

/**
 * High-level message types for the Modlens local IPC protocol.
 */
public enum MessageType {
    HANDSHAKE,
    HANDSHAKE_ACK,
    TELEMETRY_BATCH,
    START_SESSION,
    STOP_SESSION,
    HEARTBEAT,
    ERROR
}
