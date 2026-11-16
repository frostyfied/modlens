package com.modlens.neoforge.collector;

import com.modlens.core.buffer.TelemetryBuffer;
import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.Objects;

/**
 * Client-side performance collector measuring frame rate.
 * Only loaded on client distributions.
 */
public class ClientPerformanceCollector {

    private final TelemetryBuffer buffer;
    private long tickCounter = 0;

    public ClientPerformanceCollector(TelemetryBuffer buffer) {
        this.buffer = Objects.requireNonNull(buffer, "buffer cannot be null");
    }

    @SubscribeEvent
    public void onClientTick(ClientTickEvent.Post event) {
        tickCounter++;
        // Sample FPS every 10 ticks (~twice a second) to avoid duplicate metric noise
        if (tickCounter % 10 == 0) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                int fps = mc.getFps();
                if (fps > 0) {
                    buffer.offer(MetricSample.now(MetricType.FPS, fps));
                }
            }
        }
    }
}
