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

    void onError(Throwable throwable);
}
