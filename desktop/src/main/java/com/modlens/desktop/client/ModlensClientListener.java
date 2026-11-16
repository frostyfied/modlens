package com.modlens.desktop.client;

import com.modlens.core.model.EnvironmentInfo;
import com.modlens.core.model.TelemetryBatch;

/**
 * Callback listener for events received from the running Minecraft Modlens mod.
 */
public interface ModlensClientListener {

    void onConnected();

    void onDisconnected(int code, String reason, boolean remote);

    void onHandshakeAuthenticated(EnvironmentInfo environmentInfo);

    void onTelemetryBatchReceived(TelemetryBatch batch);

    void onRecordingStatusChanged(com.modlens.core.protocol.RecordingStatusPayload status);

    void onProfilingReportReceived(com.modlens.core.profiler.model.ProfilingReport report);

    void onStartupReportReceived(com.modlens.core.startup.StartupReport report);

    void onBenchmarkProgress(com.modlens.core.benchmark.BenchmarkProgressPayload progress);

    void onBenchmarkResult(com.modlens.core.benchmark.BenchmarkResult result);

    void onError(Throwable throwable);
}
