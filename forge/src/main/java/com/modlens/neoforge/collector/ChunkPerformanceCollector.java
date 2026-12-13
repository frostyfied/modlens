package com.modlens.neoforge.collector;

import com.modlens.core.buffer.TelemetryBuffer;
import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.level.ChunkDataEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.TickEvent.ServerTickEvent;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * High-precision chunk and world generation performance collector.
 * Separates new terrain/structure generation, disk loading, saving I/O, and worker thread queue backlogs.
 */
public class ChunkPerformanceCollector {

    private final TelemetryBuffer buffer;

    private final AtomicInteger newlyGeneratedCounter = new AtomicInteger(0);
    private final AtomicInteger diskLoadedCounter = new AtomicInteger(0);
    private final AtomicInteger savedChunksCounter = new AtomicInteger(0);
    private final AtomicInteger unloadedChunksCounter = new AtomicInteger(0);

    private long tickCounter = 0;

    public ChunkPerformanceCollector(TelemetryBuffer buffer) {
        this.buffer = Objects.requireNonNull(buffer, "buffer cannot be null");
    }

    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() != null && !event.getLevel().isClientSide()) {
            if (event.isNewChunk()) {
                newlyGeneratedCounter.incrementAndGet();
            } else {
                diskLoadedCounter.incrementAndGet();
            }
        }
    }

    @SubscribeEvent
    public void onChunkSave(ChunkDataEvent.Save event) {
        savedChunksCounter.incrementAndGet();
    }

    @SubscribeEvent
    public void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() != null && !event.getLevel().isClientSide()) {
            unloadedChunksCounter.incrementAndGet();
        }
    }

    @SubscribeEvent
    public void onServerTickPost(ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        tickCounter++;
        // Sample every 10 ticks (approx 500 ms) to align with telemetry batch intervals
        if (tickCounter % 10 == 0) {
            MinecraftServer server = event.getServer();
            if (server == null) return;

            int totalPendingTasks = 0;
            for (ServerLevel level : server.getAllLevels()) {
                if (level != null && level.getChunkSource() != null) {
                    totalPendingTasks += level.getChunkSource().getPendingTasksCount();
                }
            }

            buffer.offer(MetricSample.now(MetricType.CHUNK_PENDING_TASKS, totalPendingTasks));

            int newGen = newlyGeneratedCounter.getAndSet(0);
            int diskLoad = diskLoadedCounter.getAndSet(0);
            int saved = savedChunksCounter.getAndSet(0);

            if (newGen > 0) {
                buffer.offer(MetricSample.now(MetricType.CHUNK_GEN_COUNT, newGen));
            }
            if (diskLoad > 0) {
                buffer.offer(MetricSample.now(MetricType.CHUNK_LOAD_COUNT, diskLoad));
            }
            if (saved > 0) {
                buffer.offer(MetricSample.now(MetricType.CHUNK_SAVE_COUNT, saved));
            }
        }
    }
}
