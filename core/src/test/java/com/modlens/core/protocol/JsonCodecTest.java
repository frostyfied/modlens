package com.modlens.core.protocol;

import com.modlens.core.model.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JsonCodecTest {

    @Test
    @DisplayName("Should serialize and deserialize EnvironmentInfo with ModInfo list")
    void shouldRoundTripEnvironmentInfo() {
        List<ModInfo> mods = List.of(
                new ModInfo("minecraft", "Minecraft", "1.21.1"),
                new ModInfo("modlens", "Modlens", "0.1.0-alpha")
        );
        EnvironmentInfo env = new EnvironmentInfo("1.21.1", "NeoForge", "21.1.266", "0.1.0-alpha", "21.0.10", "Windows 11", mods);

        String json = JsonCodec.toJson(env);
        assertNotNull(json);

        EnvironmentInfo deserialized = JsonCodec.fromJson(json, EnvironmentInfo.class);
        assertEquals(env.minecraftVersion(), deserialized.minecraftVersion());
        assertEquals(env.loaderName(), deserialized.loaderName());
        assertEquals(2, deserialized.installedMods().size());
        assertEquals("modlens", deserialized.installedMods().get(1).modId());
    }

    @Test
    @DisplayName("Should serialize and deserialize TelemetryBatch")
    void shouldRoundTripTelemetryBatch() {
        EnvironmentInfo env = EnvironmentInfo.createCurrent("1.21.1", "NeoForge", "21.1.266", "0.1.0");
        List<MetricSample> samples = List.of(
                new MetricSample(MetricType.FPS, 60.0, 1000L),
                new MetricSample(MetricType.TICK_TIME_MS, 12.5, 1000L)
        );
        TelemetryBatch batch = new TelemetryBatch("session-1", 1000L, env, samples);

        String json = JsonCodec.toJson(batch);
        assertNotNull(json);

        TelemetryBatch deserialized = JsonCodec.fromJson(json, TelemetryBatch.class);
        assertEquals("session-1", deserialized.sessionId());
        assertEquals(2, deserialized.samples().size());
        assertEquals(60.0, deserialized.samples().get(0).value());
    }

    @Test
    @DisplayName("Should serialize and deserialize ProtocolMessage")
    void shouldRoundTripProtocolMessage() {
        ProtocolMessage msg = ProtocolMessage.create(MessageType.HANDSHAKE, "sess-xyz", "{\"token\":\"secret-123\"}");

        String json = JsonCodec.toJson(msg);
        assertNotNull(json);

        ProtocolMessage deserialized = JsonCodec.fromJson(json, ProtocolMessage.class);
        assertEquals("1.0", deserialized.protocolVersion());
        assertEquals(MessageType.HANDSHAKE, deserialized.type());
        assertEquals("sess-xyz", deserialized.sessionId());
        assertTrue(deserialized.payloadJson().contains("secret-123"));
    }
}
