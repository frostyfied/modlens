package com.modlens.neoforge;

import com.mojang.logging.LogUtils;
import com.modlens.core.buffer.TelemetryBuffer;
import com.modlens.core.model.EnvironmentInfo;
import com.modlens.core.model.ModInfo;
import com.modlens.neoforge.collector.ChunkPerformanceCollector;
import com.modlens.neoforge.collector.ClientPerformanceCollector;
import com.modlens.neoforge.collector.JvmPerformanceCollector;
import com.modlens.neoforge.collector.ServerPerformanceCollector;
import com.modlens.neoforge.ipc.ModlensLocalServer;
import com.modlens.neoforge.telemetry.TelemetryWorker;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModContainer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.common.MinecraftForge;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Main Forge mod entry point for Modlens on Minecraft 1.20.1.
 * <p>
 * Initializes metric collectors, the non-blocking telemetry buffer, and the local IPC server.
 */
@Mod(ModlensMod.MOD_ID)
public class ModlensMod {

    public static final String MOD_ID = "modlens";
    private static final Logger LOGGER = LogUtils.getLogger();

    private final TelemetryBuffer telemetryBuffer;
    private final EnvironmentInfo environmentInfo;
    private final com.modlens.neoforge.startup.StartupTracker startupTracker;
    private ModlensLocalServer localServer;
    private TelemetryWorker telemetryWorker;
    private com.modlens.neoforge.profiler.JfrController jfrController;
    private com.modlens.neoforge.benchmark.BenchmarkRunner benchmarkRunner;

    public ModlensMod() {
        IEventBus modEventBus = net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus();
        ModContainer modContainer = net.minecraftforge.fml.ModLoadingContext.get().getActiveContainer();
        com.modlens.neoforge.benchmark.ResponseProbe.register();
        String modVersion = modContainer.getModInfo().getVersion().toString();

        // 1. Collect installed mod metadata
        List<ModInfo> installedMods = new ArrayList<>();
        ModList.get().getMods().forEach(info -> {
            installedMods.add(new ModInfo(
                    info.getModId(),
                    info.getDisplayName(),
                    info.getVersion().toString()
            ));
        });

        // 2. Initialize startup performance tracker immediately
        this.startupTracker = FMLEnvironment.dist == Dist.CLIENT ? new com.modlens.neoforge.startup.StartupTracker(installedMods) : null;
        if (FMLEnvironment.dist == Dist.CLIENT) {
            modEventBus.addListener((net.minecraftforge.client.event.RegisterKeyMappingsEvent e) ->
                    e.register(com.modlens.neoforge.benchmark.ClientBenchmarkEvents.MARK_HITCH));
            MinecraftForge.EVENT_BUS.register(startupTracker);
            modEventBus.addListener((net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent e) -> startupTracker.markClientSetup());
        }

        // 2. Build canonical environment info
        this.environmentInfo = EnvironmentInfo.createCurrent(
                "1.20.1",
                "Forge",
                net.minecraftforge.versions.forge.ForgeVersion.getVersion(),
                modVersion,
                installedMods
        );

        LOGGER.info("[Modlens] Initializing Modlens {} on Forge 1.20.1 ({} mods detected)",
                modVersion, installedMods.size());

        // 3. Initialize bounded telemetry buffer
        this.telemetryBuffer = new TelemetryBuffer(2048);

        // 4. Register lifecycle and common setup
        modEventBus.addListener(this::onCommonSetup);

        // 5. Register in-game server collector
        ServerPerformanceCollector serverCollector = new ServerPerformanceCollector(telemetryBuffer);
        MinecraftForge.EVENT_BUS.register(serverCollector);

        // 6. Register chunk and world-generation performance collector
        ChunkPerformanceCollector chunkCollector = new ChunkPerformanceCollector(telemetryBuffer);
        MinecraftForge.EVENT_BUS.register(chunkCollector);

        // 7. Register client-specific collector if running on physical client
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ClientPerformanceCollector clientCollector = new ClientPerformanceCollector(telemetryBuffer);
            MinecraftForge.EVENT_BUS.register(clientCollector);
            LOGGER.debug("[Modlens] Registered client performance collector");
        }
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        Path gameDir = FMLPaths.GAMEDIR.get();
        LOGGER.info("[Modlens] Launching local IPC server with game directory: {}", gameDir);

        // Start localhost WebSocket server
        this.localServer = new ModlensLocalServer(gameDir, environmentInfo);
        this.localServer.start();

        // Start background telemetry worker
        JvmPerformanceCollector jvmCollector = new JvmPerformanceCollector(telemetryBuffer);
        this.telemetryWorker = new TelemetryWorker(telemetryBuffer, localServer, jvmCollector, environmentInfo);
        this.telemetryWorker.start();

        // Initialize JFR Profiling controller
        this.jfrController = new com.modlens.neoforge.profiler.JfrController(gameDir, localServer, environmentInfo);
        this.jfrController.setIndexer(ModlensMod::indexRuntimeMods);
        this.localServer.setJfrController(jfrController);

        // Connect startup tracker to local IPC server
        if (startupTracker != null) this.startupTracker.markCommonSetup();
        this.localServer.setStartupTracker(startupTracker);
        if (startupTracker != null) this.startupTracker.setLocalServer(localServer);

        // Initialize Repeatable Benchmark runner
        this.benchmarkRunner = new com.modlens.neoforge.benchmark.BenchmarkRunner(localServer);
        this.localServer.setBenchmarkRunner(benchmarkRunner);
        MinecraftForge.EVENT_BUS.register(benchmarkRunner);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            MinecraftForge.EVENT_BUS.register(new com.modlens.neoforge.benchmark.ClientBenchmarkEvents(benchmarkRunner, gameDir, jfrController));
        }

        // Ensure clean server shutdown on JVM termination
        Runtime.getRuntime().addShutdownHook(new Thread(this::shutdown, "Modlens-Shutdown-Hook"));
    }

    private static void indexRuntimeMods(com.modlens.core.profiler.attribution.ModAttributor attributor) {
        for (var file : net.minecraftforge.fml.ModList.get().getModFiles()) {
            java.nio.file.Path path = file.getFile().getFilePath();
            if (!java.nio.file.Files.isRegularFile(path) || !path.getFileSystem().equals(java.nio.file.FileSystems.getDefault())) continue;
            String owner = file.getMods().stream().map(mod -> mod.getModId()).sorted()
                    .collect(java.util.stream.Collectors.joining("+"));
            try { attributor.indexJar(path, owner); }
            catch (java.io.IOException e) { LOGGER.warn("Cannot index {}", path, e); }
        }
    }

    private void shutdown() {

        if (jfrController != null) {
            jfrController.shutdown();
        }
        if (telemetryWorker != null) {
            telemetryWorker.stop();
        }
        if (localServer != null) {
            localServer.shutdown();
        }
    }

    public TelemetryBuffer getTelemetryBuffer() {
        return telemetryBuffer;
    }

    public EnvironmentInfo getEnvironmentInfo() {
        return environmentInfo;
    }

    public ModlensLocalServer getLocalServer() {
        return localServer;
    }
}
