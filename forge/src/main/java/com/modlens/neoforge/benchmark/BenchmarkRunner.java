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
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.event.TickEvent.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import com.modlens.core.benchmark.RunEvidence;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.server.ServerLifecycleHooks;
import java.util.function.Consumer;

/**
 * Game-side execution coordinator for controlled, repeatable benchmarks.
 * Handles high-precision timing, fixed anchor coordinates, automated waypoint navigation,
 * optional pre-flight chunk generation, and statistical aggregation.
 */
public class BenchmarkRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(BenchmarkRunner.class);

    private final ModlensLocalServer localServer;
    private final List<Double> frameTimes = new ArrayList<>();
    private final List<Double> msptSamples = new ArrayList<>();

    private volatile BenchmarkState state = BenchmarkState.CANCELLED;
    private volatile BenchmarkConfig currentConfig = null;


    // Movement automation & fixed anchor state
    double startX = 0, startY = 100, startZ = 0;
    double endX = 0, endY = 100, endZ = 300;
    float startYaw = 0, startPitch = 0;
    private boolean pregenerationCompleted = false;

    // Server-side timing
    private long serverTickStartNano = 0;
    private int serverTickCount = 0;

    // Environment snapshot
    private String worldSeed = "Unknown";
    String dimension = "minecraft:overworld";
    String startLocation = "0, 100, 0";
    private int generatedChunksCount = 0;
    private int loadedChunksCount = 0;

    long measurementStart, previousFrame, nextProgress, warmupStart;
    private long measuredEpoch;
    private long peakUsed, heapSum, heapCount;
    private int preparationIndex, routeIndex;
    final List<Double> serverRoundTripMs = new ArrayList<>();
    private final List<Double> chunkReadyMs = new ArrayList<>();
    private static final net.minecraft.server.level.TicketType<Long> PROBE_TICKET =
            net.minecraft.server.level.TicketType.create("modlens_probe", Long::compare, 600);
    private net.minecraft.world.level.ChunkPos requestedChunk;
    private long requestStart, refreshTicketAt;
    private ServerLevel requestLevel;
    final Map<String, String> settings = new TreeMap<>();
    private Consumer<BenchmarkResult> completed = result -> {};

    interface Driver {
        boolean prepare(BenchmarkConfig config);
        void move(BenchmarkConfig config);
        void restore();
        void execute(Runnable task);
    }
    Driver driver;

    public void onCompleted(Consumer<BenchmarkResult> callback) { completed = callback; }

    public void requestStart(BenchmarkConfig config) {
        if (driver != null) {
            driver.execute(() -> startBenchmark(config));
        } else if (ServerLifecycleHooks.getCurrentServer() != null) {
            ServerLifecycleHooks.getCurrentServer().execute(() -> startBenchmark(config));
        }
    }

    public void requestCancel() {
        if (driver != null) driver.execute(this::cancelBenchmark);
        else if (ServerLifecycleHooks.getCurrentServer() != null)
            ServerLifecycleHooks.getCurrentServer().execute(this::cancelBenchmark);
    }

    public BenchmarkRunner(ModlensLocalServer localServer) {
        this.localServer = Objects.requireNonNull(localServer, "localServer cannot be null");
    }

    public synchronized void startBenchmark(BenchmarkConfig config) {
        if (state == BenchmarkState.WARMING_UP || state == BenchmarkState.MEASURING) {
            broadcastProgress();
            return;
        }
        this.currentConfig = Objects.requireNonNull(config, "config cannot be null");
        this.state = BenchmarkState.WARMING_UP;
        this.serverTickCount = 0;
        this.frameTimes.clear();
        this.msptSamples.clear();
        this.generatedChunksCount = 0;
        this.loadedChunksCount = 0;
        this.pregenerationCompleted = false;

        warmupStart = System.nanoTime();
        measurementStart = previousFrame = nextProgress = peakUsed = heapSum = heapCount = 0;
        preparationIndex = routeIndex = 0;
        chunkReadyMs.clear();
        serverRoundTripMs.clear();
        worldSeed = "Unknown";
        settings.clear();
        settings.put("java", System.getProperty("java.version"));
        settings.put("side", FMLEnvironment.dist.name());
        settings.put("minecraft", net.minecraft.SharedConstants.getCurrentVersion().getName());
        settings.put("forge", ModList.get().getModContainerById("forge").map(
                mod -> mod.getModInfo().getVersion().toString()).orElse("unknown"));
        settings.put("os", System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        settings.put("jvmFlags", java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .filter(arg -> arg.startsWith("-Xmx") || arg.startsWith("-Xms") || arg.startsWith("-XX:"))
                .collect(java.util.stream.Collectors.joining(" ")));
        settings.put("heapLimit", Long.toString(Runtime.getRuntime().maxMemory()));
        pregenerationCompleted = !config.pregenerateChunks();
        if (driver != null && !driver.prepare(config)) {
            cancelBenchmark();
            return;
        }
        if (driver == null) {
            var server = ServerLifecycleHooks.getCurrentServer();
            var spawn = server.overworld().getSharedSpawnPos();
            startX = config.customAnchorX() == null ? spawn.getX() : config.customAnchorX();
            startZ = config.customAnchorZ() == null ? spawn.getZ() : config.customAnchorZ();
            endX = startX;
            endZ = startZ + config.flightDistanceBlocks();
            startLocation = "Server anchor " + startX + ", " + startZ;
        }
        if (driver == null && config.scenario() == BenchmarkScenario.FLIGHT_WAYPOINT) {
            cancelBenchmark();
            return;
        }
        LOGGER.info("[Modlens-Benchmark] Starting benchmark '{}' (Scenario: {}, Anchor: {}, Pre-gen: {})",
                config.testName(), config.scenario().getDisplayName(), startLocation, config.pregenerateChunks());

        broadcastProgress();
    }

    public synchronized void cancelBenchmark() {
        if (state == BenchmarkState.WARMING_UP || state == BenchmarkState.MEASURING) {
            LOGGER.info("[Modlens-Benchmark] Benchmark '{}' cancelled by user", currentConfig != null ? currentConfig.testName() : "");
            this.state = BenchmarkState.CANCELLED;
            if (driver != null) driver.restore();
            broadcastProgress();
        }
    }

    public BenchmarkState getState() {
        return state;
    }

    public void recordFrame(long now) {
        if (state != BenchmarkState.MEASURING) return;
        if (previousFrame != 0 && now > previousFrame) frameTimes.add((now - previousFrame) / 1e6);
        previousFrame = now;
    }

    public synchronized void clientTick() {
        if (state != BenchmarkState.WARMING_UP && state != BenchmarkState.MEASURING) return;
        driver.move(currentConfig);
        if (state == BenchmarkState.CANCELLED) return;
        advance(System.nanoTime());
    }

    private void advance(long now) {
        if (!pregenerationCompleted) return;
        if (state == BenchmarkState.WARMING_UP && now - warmupStart >= currentConfig.warmupDurationSec() * 1_000_000_000L) {
            state = BenchmarkState.MEASURING;
            measurementStart = now;
            measuredEpoch = System.currentTimeMillis();
        }
        if (state == BenchmarkState.MEASURING) {
            Runtime runtime = Runtime.getRuntime();
            long used = runtime.totalMemory() - runtime.freeMemory();
            peakUsed = Math.max(peakUsed, used);
            heapSum += used;
            heapCount++;
            if (now - measurementStart >= currentConfig.testDurationSec() * 1_000_000_000L) {
                finishAndGenerateResult();
                return;
            }
        }
        if (now >= nextProgress) {
            nextProgress = now + 500_000_000L;
            broadcastProgress();
        }
    }

    @SubscribeEvent
    public synchronized void onChunkLoad(ChunkEvent.Load event) {
        if (state != BenchmarkState.MEASURING || event.getLevel().isClientSide()) return;
        if (event.isNewChunk()) generatedChunksCount++;
        else loadedChunksCount++;
    }

    @SubscribeEvent
    public synchronized void onServerTickPre(ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.START) return;
        if (state == BenchmarkState.WARMING_UP || state == BenchmarkState.MEASURING) {
            this.serverTickStartNano = System.nanoTime();
        }
    }

    @SubscribeEvent
    public synchronized void onServerTickPost(ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        if (state != BenchmarkState.WARMING_UP && state != BenchmarkState.MEASURING) {
            releaseTicket();
            return;
        }

        long endNano = System.nanoTime();
        if (serverTickStartNano > 0) {
            double mspt = (endNano - serverTickStartNano) / 1_000_000.0;
            if (state == BenchmarkState.MEASURING && serverTickStartNano >= measurementStart) {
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

            for (var level : server.getAllLevels()) {
                if (!level.dimension().location().toString().equals(dimension)) continue;
                if (!pregenerationCompleted) {
                    int x = (int) Math.floor(Math.min(startX, endX) / 16) - 4;
                    int z = (int) Math.floor(Math.min(startZ, endZ) / 16) - 4;
                    int width = (int) Math.floor(Math.max(startX, endX) / 16) + 5 - x;
                    int depth = (int) Math.floor(Math.max(startZ, endZ) / 16) + 5 - z;
                    if (currentConfig.scenario() == BenchmarkScenario.WORLD_GEN_STRESS) {
                        x = (int) Math.floor(startX / 16) + 32;
                        z = (int) Math.floor(startZ / 16);
                        width = routeLength();
                        depth = 1;
                    }
                    if (probe(level, x + preparationIndex % width, z + preparationIndex / width, false)
                            && ++preparationIndex >= width * depth) {
                        pregenerationCompleted = true;
                        warmupStart = System.nanoTime();
                    }
                } else if (state == BenchmarkState.MEASURING && currentConfig.scenario() == BenchmarkScenario.WORLD_GEN_STRESS) {
                    // Request a corridor outside spawn. One outstanding request bounds our contribution to the queue.
                    if (routeIndex < routeLength() && probe(level, (int) Math.floor(startX / 16) + 32 + routeIndex,
                            (int) Math.floor(startZ / 16), true)) routeIndex++;
                }
                break;
            }
        }
        if (FMLEnvironment.dist == Dist.DEDICATED_SERVER) advance(System.nanoTime());
    }

    private int routeLength() {
        return Math.max(1, (int) Math.ceil(currentConfig.flightDistanceBlocks() / 16));
    }

    private boolean probe(ServerLevel level, int x, int z, boolean measure) {
        if (requestedChunk != null && (requestLevel != level || requestedChunk.x != x || requestedChunk.z != z)) releaseTicket();
        if (requestedChunk == null) {
            requestedChunk = new net.minecraft.world.level.ChunkPos(x, z);
            requestLevel = level;
            requestStart = System.nanoTime();
            refreshTicketAt = requestStart;
        }
        if (System.nanoTime() >= refreshTicketAt) {
            refreshTicketAt = System.nanoTime() + 5_000_000_000L;
            level.getChunkSource().addRegionTicket(PROBE_TICKET, requestedChunk, 2, requestedChunk.toLong());
        }
        if (level.getChunkSource().getChunkNow(x, z) == null) return false;
        if (measure) chunkReadyMs.add((System.nanoTime() - requestStart) / 1e6);
        releaseTicket();
        return true;
    }

    private void releaseTicket() {
        if (requestedChunk != null) {
            requestLevel.getChunkSource().removeRegionTicket(PROBE_TICKET, requestedChunk, 2, requestedChunk.toLong());
            requestedChunk = null;
        }
    }

    private synchronized void finishAndGenerateResult() {
        this.state = BenchmarkState.COMPLETED;
        long durationMs = (System.nanoTime() - measurementStart) / 1_000_000L;

        // Restore player position to where they were before the benchmark began
        if (driver != null) driver.restore();

        LOGGER.info("[Modlens-Benchmark] Benchmark '{}' completed (Duration: {}ms, FPS samples: {}, MSPT samples: {})",
                currentConfig.testName(), durationMs, frameTimes.size(), msptSamples.size());

        // Compute FPS statistics
        var frames = com.modlens.core.benchmark.FrameStatistics.from(frameTimes);

        // Compute MSPT statistics
        List<Double> sortedMspt = new ArrayList<>(msptSamples);
        Collections.sort(sortedMspt);

        double avgMspt = sortedMspt.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double p50Mspt = BenchmarkResult.calculatePercentile(sortedMspt, 50.0);
        double p95Mspt = BenchmarkResult.calculatePercentile(sortedMspt, 95.0);
        double p99Mspt = BenchmarkResult.calculatePercentile(sortedMspt, 99.0);
        double maxMspt = sortedMspt.isEmpty() ? 0.0 : sortedMspt.get(sortedMspt.size() - 1);

        // Installed mods
        List<String> installedModIds = new ArrayList<>();
        ModList.get().getMods().forEach(m -> installedModIds.add(m.getModId()));

        BenchmarkResult result = new BenchmarkResult(
                currentConfig.benchmarkId(),
                currentConfig.testName(),
                currentConfig.scenario(),
                measuredEpoch,
                durationMs,
                serverTickCount,
                frameTimes.size(),
                frames.avgFps(), frames.minFps(), frames.maxFps(), frames.p5Fps(), frames.low1(), frames.low01(),
                avgMspt, p50Mspt, p95Mspt, p99Mspt, maxMspt,
                peakUsed, heapCount == 0 ? 0 : heapSum / heapCount,
                generatedChunksCount, loadedChunksCount,
                worldSeed, dimension, startLocation,
                installedModIds.size(), installedModIds,
                new RunEvidence(2, currentConfig, frameTimes, msptSamples, settings,
                        frames.p50(), frames.p95(), frames.p99(), frames.hitches(),
                        durationMs > 0 ? 1000.0 * serverTickCount / durationMs : 0, chunkReadyMs, serverRoundTripMs)
        );

        // Broadcast result to desktop
        ProtocolMessage resultMsg = ProtocolMessage.create(
                MessageType.BENCHMARK_RESULT,
                localServer.getSessionId(),
                JsonCodec.toJson(result)
        );
        localServer.broadcastTelemetry(resultMsg);
        completed.accept(result);

        broadcastProgress();
    }

    private void broadcastProgress() {
        int totalSec = currentConfig != null ? currentConfig.warmupDurationSec() + currentConfig.testDurationSec() : 35;
        int elapsedSec = (int) Math.min(totalSec, Math.max(0L, (System.nanoTime() - warmupStart) / 1_000_000_000L));
        double pct = totalSec > 0 ? (elapsedSec / (double) totalSec) * 100.0 : 0.0;

        double currentFps = frameTimes.isEmpty() ? 0.0 : 1000.0 / frameTimes.get(frameTimes.size() - 1);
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
