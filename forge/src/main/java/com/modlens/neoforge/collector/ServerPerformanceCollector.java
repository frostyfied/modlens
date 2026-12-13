package com.modlens.neoforge.collector;

import com.modlens.core.buffer.TelemetryBuffer;
import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent.ServerTickEvent;

import java.util.Objects;

/**
 * High-precision server performance collector measuring tick duration (MSPT),
 * tick rate (TPS), loaded chunk counts, and active entities.
 */
public class ServerPerformanceCollector {

    private final TelemetryBuffer buffer;
    private long tickStartNano = 0;
    private long tickCounter = 0;

    public ServerPerformanceCollector(TelemetryBuffer buffer) {
        this.buffer = Objects.requireNonNull(buffer, "buffer cannot be null");
    }

    @SubscribeEvent
    public void onServerTickPre(ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.START) return;
        this.tickStartNano = System.nanoTime();
    }

    @SubscribeEvent
    public void onServerTickPost(ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        long endNano = System.nanoTime();
        if (tickStartNano > 0) {
            long durationNano = endNano - tickStartNano;
            double mspt = durationNano / 1_000_000.0;
            buffer.offer(MetricSample.now(MetricType.TICK_TIME_MS, mspt));
        }

        tickCounter++;
        // Sample level-wide metrics every five seconds (100 ticks) to minimize overhead
        if (tickCounter % 100 == 0) {
            collectWorldMetrics(event.getServer());
        }
    }

    private void collectWorldMetrics(MinecraftServer server) {
        if (server == null) return;

        int totalLoadedChunks = 0;
        int totalEntities = 0;

        for (ServerLevel level : server.getAllLevels()) {
            if (level != null && level.getChunkSource() != null) {
                totalLoadedChunks += level.getChunkSource().getLoadedChunksCount();
                if (level.getAllEntities() != null) {
                    for (var entity : level.getAllEntities()) {
                        totalEntities++;
                    }
                }
            }
        }

        buffer.offer(MetricSample.now(MetricType.LOADED_CHUNKS, totalLoadedChunks));
        buffer.offer(MetricSample.now(MetricType.ENTITY_COUNT, totalEntities));
    }
}
