package com.modlens.neoforge.benchmark;

import com.modlens.core.benchmark.BenchmarkConfig;
import com.modlens.core.benchmark.BenchmarkProgressPayload;
import com.modlens.core.benchmark.BenchmarkProgressPayload.BenchmarkState;
import com.modlens.core.benchmark.BenchmarkResult;
import com.modlens.core.benchmark.BenchmarkScenario;
import com.modlens.core.protocol.MessageType;
import com.modlens.core.protocol.ProtocolMessage;
import com.modlens.core.protocol.JsonCodec;
import com.modlens.neoforge.ipc.ModlensLocalServer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Game-side execution coordinator for controlled, repeatable benchmarks.
 * Handles high-precision timing, fixed anchor coordinates, automated waypoint navigation,
 * optional pre-flight chunk generation, and statistical aggregation.
 */
public class BenchmarkRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(BenchmarkRunner.class);

    private final ModlensLocalServer localServer;
    private final List<Double> fpsSamples = new CopyOnWriteArrayList<>();
    private final List<Double> msptSamples = new CopyOnWriteArrayList<>();

    private volatile BenchmarkState state = BenchmarkState.CANCELLED;
    private volatile BenchmarkConfig currentConfig = null;

    private long benchmarkStartNano = 0;
    private int totalWarmupTicks = 0;
    private int totalMeasureTicks = 0;
    private int elapsedWarmupTicks = 0;
    private int elapsedMeasureTicks = 0;

    // Original player state to restore upon completion/cancellation
    private double originalX = 0, originalY = 0, originalZ = 0;
    private float originalYaw = 0, originalPitch = 0;
    private boolean hasOriginalPosition = false;

    // Movement automation & fixed anchor state
    private double startX = 0, startY = 100, startZ = 0;
    private double endX = 0, endY = 100, endZ = 300;
    private float startYaw = 0, startPitch = 0;
    private boolean pregenerationCompleted = false;

    // Server-side timing
    private long serverTickStartNano = 0;
    private int serverTickCount = 0;
    private int renderFrameCount = 0;

    // Environment snapshot
    private String worldSeed = "Unknown";
    private String dimension = "minecraft:overworld";
    private String startLocation = "0, 100, 0";
    private int generatedChunksCount = 0;
    private int loadedChunksCount = 0;

    public BenchmarkRunner(ModlensLocalServer localServer) {
        this.localServer = Objects.requireNonNull(localServer, "localServer cannot be null");
    }

    public synchronized void startBenchmark(BenchmarkConfig config) {
        this.currentConfig = Objects.requireNonNull(config, "config cannot be null");
        this.state = BenchmarkState.WARMING_UP;
        this.totalWarmupTicks = config.warmupDurationSec() * 20;
        this.totalMeasureTicks = config.testDurationSec() * 20;
        this.elapsedWarmupTicks = 0;
        this.elapsedMeasureTicks = 0;
        this.serverTickCount = 0;
        this.renderFrameCount = 0;
        this.fpsSamples.clear();
        this.msptSamples.clear();
        this.generatedChunksCount = 0;
        this.loadedChunksCount = 0;
        this.pregenerationCompleted = false;
        this.benchmarkStartNano = System.nanoTime();

        // Snapshot original player position and set up fixed anchor
        if (FMLEnvironment.dist == Dist.CLIENT) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.player != null) {
                LocalPlayer p = mc.player;
                this.originalX = p.getX();
                this.originalY = p.getY();
                this.originalZ = p.getZ();
                this.originalYaw = p.getYRot();
                this.originalPitch = p.getXRot();
                this.hasOriginalPosition = true;

                // Determine anchor point
                if (config.customAnchorX() != null) {
                    this.startX = config.customAnchorX();
                    this.startY = config.customAnchorY() != null ? config.customAnchorY() : p.getY();
                    this.startZ = config.customAnchorZ() != null ? config.customAnchorZ() : p.getZ();
                    this.startYaw = config.customAnchorYaw() != null ? config.customAnchorYaw() : 0.0f;
                    this.startPitch = config.customAnchorPitch() != null ? config.customAnchorPitch() : 0.0f;
                } else {
                    this.startX = Math.floor(p.getX()) + 0.5;
                    this.startY = Math.floor(p.getY());
                    this.startZ = Math.floor(p.getZ()) + 0.5;
                    // Standardize: Look strictly North (0.0°) with level horizon (0.0°) for 1:1 view frustum
                    this.startYaw = 0.0f;
                    this.startPitch = 0.0f;
                }

                this.startLocation = String.format("X: %.0f, Y: %.0f, Z: %.0f (Yaw: %.0f°)", startX, startY, startZ, startYaw);

                // Teleport player to start anchor immediately
                p.setPos(startX, startY, startZ);
                p.setYRot(startYaw);
                p.setXRot(startPitch);
                p.setDeltaMovement(0, 0, 0);

                // Waypoint flight trajectory along looking direction
                double rad = Math.toRadians(startYaw);
                double dist = config.flightDistanceBlocks();
                this.endX = startX - Math.sin(rad) * dist;
                this.endY = startY;
                this.endZ = startZ + Math.cos(rad) * dist;

                if (mc.level != null) {
                    this.dimension = mc.level.dimension().location().toString();
                }
            }
        }

        LOGGER.info("[Modlens-Benchmark] Starting benchmark '{}' (Scenario: {}, Anchor: {}, Pre-gen: {})",
                config.testName(), config.scenario().getDisplayName(), startLocation, config.pregenerateChunks());

        broadcastProgress();
    }

    public synchronized void cancelBenchmark() {
        if (state == BenchmarkState.WARMING_UP || state == BenchmarkState.MEASURING) {
            LOGGER.info("[Modlens-Benchmark] Benchmark '{}' cancelled by user", currentConfig != null ? currentConfig.testName() : "");
            this.state = BenchmarkState.CANCELLED;
            restorePlayerPosition();
            broadcastProgress();
        }
    }

    public BenchmarkState getState() {
        return state;
    }

    @SubscribeEvent
    public void onClientTick(ClientTickEvent.Post event) {
        if (state != BenchmarkState.WARMING_UP && state != BenchmarkState.MEASURING) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;

        // Waypoint flight automation
        if (currentConfig != null && currentConfig.scenario() == BenchmarkScenario.FLIGHT_WAYPOINT && mc.player != null) {
            driveWaypointFlight(mc.player);
        } else if (currentConfig != null && currentConfig.scenario() == BenchmarkScenario.IDLE_STATIONARY && mc.player != null) {
            // Lock position for stationary test
            mc.player.setPos(startX, startY, startZ);
            mc.player.setYRot(startYaw);
            mc.player.setXRot(startPitch);
            mc.player.setDeltaMovement(0, 0, 0);
        }

        // Measure FPS
        int fps = mc.getFps();
        if (fps > 0) {
            renderFrameCount++;
            if (state == BenchmarkState.MEASURING) {
                fpsSamples.add((double) fps);
            }
        }

        // Progress state machine
        if (state == BenchmarkState.WARMING_UP) {
            elapsedWarmupTicks++;
            if (elapsedWarmupTicks >= totalWarmupTicks) {
                LOGGER.info("[Modlens-Benchmark] Warmup complete. Beginning measurement phase...");
                this.state = BenchmarkState.MEASURING;
                this.fpsSamples.clear();
                this.msptSamples.clear();
            }
            if (elapsedWarmupTicks % 10 == 0) broadcastProgress();
        } else if (state == BenchmarkState.MEASURING) {
            elapsedMeasureTicks++;
            if (elapsedMeasureTicks % 10 == 0) broadcastProgress();

            if (elapsedMeasureTicks >= totalMeasureTicks) {
                finishAndGenerateResult();
            }
        }
    }

    private void driveWaypointFlight(LocalPlayer player) {
        if (state == BenchmarkState.MEASURING && totalMeasureTicks > 0) {
            double progress = (double) elapsedMeasureTicks / totalMeasureTicks;
            progress = Math.max(0.0, Math.min(1.0, progress));

            double currentX = startX + progress * (endX - startX);
            double currentY = startY;
            double currentZ = startZ + progress * (endZ - startZ);

            player.setPos(currentX, currentY, currentZ);
            player.setDeltaMovement(0, 0, 0);
            player.setYRot(startYaw);
            player.setXRot(startPitch);
        }
    }

    @SubscribeEvent
    public void onServerTickPre(ServerTickEvent.Pre event) {
        if (state == BenchmarkState.WARMING_UP || state == BenchmarkState.MEASURING) {
            this.serverTickStartNano = System.nanoTime();
        }
    }

    @SubscribeEvent
    public void onServerTickPost(ServerTickEvent.Post event) {
        if (state != BenchmarkState.WARMING_UP && state != BenchmarkState.MEASURING) {
            return;
        }

        long endNano = System.nanoTime();
        if (serverTickStartNano > 0) {
            double mspt = (endNano - serverTickStartNano) / 1_000_000.0;
            if (state == BenchmarkState.MEASURING) {
                serverTickCount++;
                msptSamples.add(mspt);
            }
        }

        MinecraftServer server = event.getServer();
        if (server != null) {
            if ("Unknown".equals(worldSeed)) {
                try {
                    this.worldSeed = String.valueOf(server.getWorldData().worldGenOptions().seed());
                } catch (Exception ignored) {}
            }

            // Normalize weather, time of day, and pre-generate chunks once during warmup
            if (state == BenchmarkState.WARMING_UP && !pregenerationCompleted) {
                this.pregenerationCompleted = true;
                ServerLevel level = server.overworld();
                if (level != null) {
                    try {
                        level.setDayTime(6000L); // Set time to noon for consistent lighting
                        level.setWeatherParameters(60000, 0, false, false);

                        if (currentConfig != null && currentConfig.pregenerateChunks()) {
                            pregenerateCorridor(level);
                        }
                    } catch (Exception e) {
                        LOGGER.warn("[Modlens-Benchmark] Could not normalize level state", e);
                    }
                }
            }
        }
    }

    private void pregenerateCorridor(ServerLevel level) {
        int minChunkX = ((int) Math.min(startX, endX) >> 4) - 4;
        int maxChunkX = ((int) Math.max(startX, endX) >> 4) + 4;
        int minChunkZ = ((int) Math.min(startZ, endZ) >> 4) - 4;
        int maxChunkZ = ((int) Math.max(startZ, endZ) >> 4) + 4;

        LOGGER.info("[Modlens-Benchmark] Pre-generating corridor chunks from ({}, {}) to ({}, {})...",
                minChunkX, minChunkZ, maxChunkX, maxChunkZ);

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                try {
                    level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, true);
                } catch (Exception ignored) {}
            }
        }
    }

    private synchronized void finishAndGenerateResult() {
        this.state = BenchmarkState.COMPLETED;
        long durationMs = (System.nanoTime() - benchmarkStartNano) / 1_000_000L;

        // Restore player position to where they were before the benchmark began
        restorePlayerPosition();

        LOGGER.info("[Modlens-Benchmark] Benchmark '{}' completed (Duration: {}ms, FPS samples: {}, MSPT samples: {})",
                currentConfig.testName(), durationMs, fpsSamples.size(), msptSamples.size());

        // Compute FPS statistics
        List<Double> sortedFps = new ArrayList<>(fpsSamples);
        Collections.sort(sortedFps);

        double avgFps = sortedFps.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double minFps = sortedFps.isEmpty() ? 0.0 : sortedFps.get(0);
        double maxFps = sortedFps.isEmpty() ? 0.0 : sortedFps.get(sortedFps.size() - 1);
        double p5Fps = BenchmarkResult.calculatePercentile(sortedFps, 5.0);

        // 1% Low FPS (average of the lowest 1% of frames)
        double p1LowFps = calculateLowAverage(sortedFps, 0.01);
        // 0.1% Low FPS (average of the lowest 0.1% of frames)
        double p01LowFps = calculateLowAverage(sortedFps, 0.001);

        // Compute MSPT statistics
        List<Double> sortedMspt = new ArrayList<>(msptSamples);
        Collections.sort(sortedMspt);

        double avgMspt = sortedMspt.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double p50Mspt = BenchmarkResult.calculatePercentile(sortedMspt, 50.0);
        double p95Mspt = BenchmarkResult.calculatePercentile(sortedMspt, 95.0);
        double p99Mspt = BenchmarkResult.calculatePercentile(sortedMspt, 99.0);
        double maxMspt = sortedMspt.isEmpty() ? 0.0 : sortedMspt.get(sortedMspt.size() - 1);

        // Memory stats
        Runtime runtime = Runtime.getRuntime();
        long peakHeap = runtime.totalMemory();
        long avgHeap = peakHeap - runtime.freeMemory();

        // Installed mods
        List<String> installedModIds = new ArrayList<>();
        ModList.get().getMods().forEach(m -> installedModIds.add(m.getModId()));

        BenchmarkResult result = new BenchmarkResult(
                currentConfig.benchmarkId(),
                currentConfig.testName(),
                currentConfig.scenario(),
                System.currentTimeMillis() - durationMs,
                durationMs,
                serverTickCount,
                renderFrameCount,
                avgFps, minFps, maxFps, p5Fps, p1LowFps, p01LowFps,
                avgMspt, p50Mspt, p95Mspt, p99Mspt, maxMspt,
                peakHeap, avgHeap,
                generatedChunksCount, loadedChunksCount,
                worldSeed, dimension, startLocation,
                installedModIds.size(), installedModIds
        );

        // Broadcast result to desktop
        ProtocolMessage resultMsg = ProtocolMessage.create(
                MessageType.BENCHMARK_RESULT,
                localServer.getSessionId(),
                JsonCodec.toJson(result)
        );
        localServer.broadcastTelemetry(resultMsg);

        broadcastProgress();
    }

    private void restorePlayerPosition() {
        if (hasOriginalPosition && FMLEnvironment.dist == Dist.CLIENT) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.player != null) {
                mc.player.setPos(originalX, originalY, originalZ);
                mc.player.setYRot(originalYaw);
                mc.player.setXRot(originalPitch);
                mc.player.setDeltaMovement(0, 0, 0);
                LOGGER.info("[Modlens-Benchmark] Restored player position to original location ({}, {}, {})",
                        originalX, originalY, originalZ);
            }
        }
    }

    private double calculateLowAverage(List<Double> sortedValues, double bottomFraction) {
        if (sortedValues == null || sortedValues.isEmpty()) return 0.0;
        int count = Math.max(1, (int) Math.ceil(sortedValues.size() * bottomFraction));
        double sum = 0;
        for (int i = 0; i < count; i++) {
            sum += sortedValues.get(i);
        }
        return sum / count;
    }

    private void broadcastProgress() {
        int totalSec = currentConfig != null ? currentConfig.warmupDurationSec() + currentConfig.testDurationSec() : 35;
        int elapsedSec = (elapsedWarmupTicks + elapsedMeasureTicks) / 20;
        double pct = totalSec > 0 ? (elapsedSec / (double) totalSec) * 100.0 : 0.0;

        double currentFps = fpsSamples.isEmpty() ? 0.0 : fpsSamples.get(fpsSamples.size() - 1);
        double currentMspt = msptSamples.isEmpty() ? 0.0 : msptSamples.get(msptSamples.size() - 1);

        BenchmarkProgressPayload progress = new BenchmarkProgressPayload(
                currentConfig != null ? currentConfig.benchmarkId() : "none",
                state,
                elapsedSec,
                totalSec,
                pct,
                currentFps,
                currentMspt
        );

        ProtocolMessage msg = ProtocolMessage.create(
                MessageType.BENCHMARK_PROGRESS,
                localServer.getSessionId(),
                JsonCodec.toJson(progress)
        );
        localServer.broadcastTelemetry(msg);
    }
}
