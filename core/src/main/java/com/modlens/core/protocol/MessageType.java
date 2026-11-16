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
    START_RECORDING,
    STOP_RECORDING,
    RECORDING_STATUS,
    PROFILING_REPORT,
    STARTUP_REPORT,
    START_BENCHMARK,
    CANCEL_BENCHMARK,
    BENCHMARK_PROGRESS,
    BENCHMARK_RESULT,
    HEARTBEAT,
    ERROR
}
