package com.modlens.neoforge.collector;

import com.modlens.core.buffer.TelemetryBuffer;
import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;
import net.neoforged.bus.api.SubscribeEvent;

import java.util.Objects;

/**
 * Client-side performance collector measuring frame rate.
 * Only loaded on client distributions.
 */
public class ClientPerformanceCollector {

    private final TelemetryBuffer buffer;
    private long windowStart;
    private int frames;

    public ClientPerformanceCollector(TelemetryBuffer buffer) {
        this.buffer = Objects.requireNonNull(buffer, "buffer cannot be null");
    }

    @SubscribeEvent
    public void onFrame(net.neoforged.neoforge.client.event.RenderFrameEvent.Post event) {
        long now = System.nanoTime();
        if (windowStart == 0) { windowStart = now; return; }
        frames++;
        long elapsed = now - windowStart;
        if (elapsed >= 500_000_000L) {
            buffer.offer(MetricSample.now(MetricType.FPS, frames * 1e9 / elapsed));
            frames = 0;
            windowStart = now;
        }
    }
}
