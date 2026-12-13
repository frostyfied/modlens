package com.modlens.core.protocol;

import com.modlens.core.model.EnvironmentInfo;
import java.util.Objects;

/**
 * Payload exchanged during connection handshake.
 *
 * @param token           secret authentication token
 * @param clientName      name of the client application (e.g. "Modlens-Desktop")
 * @param environmentInfo runtime environment metadata from the mod
 */
public record HandshakePayload(
        String token,
        String clientName,
        EnvironmentInfo environmentInfo
) {
    public HandshakePayload {
        Objects.requireNonNull(token, "token cannot be null");
    }

    public static HandshakePayload forClient(String token, String clientName) {
        return new HandshakePayload(token, clientName, null);
    }

    public static HandshakePayload forServerAck(String token, EnvironmentInfo environmentInfo) {
        return new HandshakePayload(token, "Modlens-" + environmentInfo.loaderName(), environmentInfo);
    }
}
