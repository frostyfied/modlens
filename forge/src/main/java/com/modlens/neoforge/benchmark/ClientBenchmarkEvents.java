package com.modlens.neoforge.benchmark;

import com.modlens.core.benchmark.BenchmarkConfig;
import com.modlens.core.benchmark.BenchmarkResult;
import com.modlens.core.protocol.JsonCodec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.event.TickEvent.RenderTickEvent;

import net.minecraft.client.player.LocalPlayer;
import com.modlens.core.benchmark.BenchmarkProgressPayload.BenchmarkState;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Interactive capture and one-shot jobs inside disposable Prism instances. */
public final class ClientBenchmarkEvents implements BenchmarkRunner.Driver {
    private record Job(String world, BenchmarkConfig config, boolean profile, boolean joinServer) {}
    private final BenchmarkRunner runner;
    private final Path directory;
    private final com.modlens.neoforge.profiler.JfrController profiler;
    public static final net.minecraft.client.KeyMapping MARK_HITCH = new net.minecraft.client.KeyMapping(
            "Mark performance hitch", org.lwjgl.glfw.GLFW.GLFW_KEY_F8, "Modlens");
    private final long[] recentFrames = new long[8192];
    private int cursor, available;
    private boolean writingMarker;
    private Job job;
    private boolean opening, started;
    private long lastProbe;

    public ClientBenchmarkEvents(BenchmarkRunner runner, Path directory, com.modlens.neoforge.profiler.JfrController profiler) {
        this.profiler = profiler;
        this.runner = runner;
        runner.driver = this;
        this.directory = directory;
        ResponseProbe.received = sent -> {
            if (sent <= lastProbe && runner.getState() == BenchmarkState.MEASURING && sent >= runner.measurementStart)
                runner.serverRoundTripMs.add((System.nanoTime() - sent) / 1e6);
        };
        Path request = directory.resolve("modlens-job.json");
        var parent = directory.toAbsolutePath().normalize().getParent();
        if (parent != null && parent.getFileName().toString().startsWith("modlens-trial-") && Files.isRegularFile(request)) {
            try {
                job = JsonCodec.fromJson(Files.readString(request), Job.class);
                if (!job.joinServer() && (job.world().isBlank() || !Path.of(job.world()).getFileName().toString().equals(job.world())
                        || !Files.isRegularFile(directory.resolve("saves").resolve(job.world()).resolve("level.dat"))))
                    throw new IOException("Invalid fixture world");
                Files.move(request, request.resolveSibling("modlens-job-started.json"));
                runner.onCompleted(this::finishTrial);
            } catch (IOException e) {
                throw new IllegalStateException("Cannot open Modlens trial", e);
            }
        }
    }

    @SubscribeEvent
    public void frame(RenderTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        long now = System.nanoTime();
        runner.recordFrame(now);
        recentFrames[cursor] = now;
        cursor = (cursor + 1) % recentFrames.length;
        available = Math.min(available + 1, recentFrames.length);
    }

    @SubscribeEvent
    public void tick(ClientTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        while (MARK_HITCH.consumeClick()) {
            if (mc.player != null && !writingMarker) markHitch(mc);
        }
        if (job != null && job.joinServer()) opening = true;
        if (job != null && !opening && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            opening = true;
            mc.createWorldOpenFlows().loadLevel(new TitleScreen(), job.world());
        }
        if (job != null && opening && !started && mc.player != null && mc.screen == null && (job.joinServer() || mc.getSingleplayerServer() != null)) {
            started = true;
            // Trial options belong to the copy. A background Prism window must keep ticking.
            mc.options.pauseOnLostFocus = false;
            if (job.profile()) profiler.startRecording(job.config().benchmarkId(), "Trial", 20);
            runner.startBenchmark(job.config());
        }
        runner.clientTick();
        long now = System.nanoTime();
        if (runner.getState() == BenchmarkState.MEASURING && now - lastProbe >= 1_000_000_000L
                && mc.getConnection() != null && ResponseProbe.CHANNEL.isRemotePresent(mc.getConnection().getConnection())) {
            lastProbe = now;
            ResponseProbe.CHANNEL.sendToServer(new ResponseProbe(now));
        }
    }

    private void markHitch(Minecraft mc) {
        long now = System.nanoTime();
        long epoch = System.currentTimeMillis();
        var samples = new java.util.ArrayList<Double>();
        long previous = 0;
        for (int i = 0; i < available; i++) {
            long timestamp = recentFrames[Math.floorMod(cursor - available + i, recentFrames.length)];
            if (now - timestamp > 10_000_000_000L) continue;
            if (previous != 0) samples.add((timestamp - previous) / 1e6);
            previous = timestamp;
        }
        var marker = java.util.Map.of("markedEpochMs", epoch, "frameTimesMs", samples);
        writingMarker = true;
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            try {
                Path folder = Files.createDirectories(directory.resolve("modlens-profiles"));
                Files.writeString(folder.resolve("hitch-" + epoch + ".json"), JsonCodec.toJson(marker));
            } catch (IOException ex) { throw new java.io.UncheckedIOException(ex); }
        }).whenComplete((unused, error) -> mc.execute(() -> {
            writingMarker = false;
            if (mc.player != null) mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                    error == null ? "Modlens saved hitch at " + epoch : "Modlens could not save hitch"), true);
        }));
    }

    private void finishTrial(BenchmarkResult result) {
        try {
            if (job.profile()) {
                var report = profiler.stopRecording();
                if (report != null) Files.writeString(directory.resolve("modlens-stack-report.json"), JsonCodec.toJson(report));
            }
            Path temp = directory.resolve("modlens-result.tmp");
            Files.writeString(temp, JsonCodec.toJson(result));
            Files.move(temp, directory.resolve("modlens-result.json"), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot save Modlens trial", e);
        } finally {
            Minecraft.getInstance().stop();
        }
    }
    // Original player state to restore upon completion/cancellation
    private double originalX = 0, originalY = 0, originalZ = 0;
    private float originalYaw = 0, originalPitch = 0;
    private boolean hasOriginalPosition = false;


    @Override
    public void execute(Runnable task) { Minecraft.getInstance().execute(task); }

    @Override
    public boolean prepare(BenchmarkConfig config) {
        hasOriginalPosition = false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || (config.pregenerateChunks() && mc.getSingleplayerServer() == null)) {
            return false;
        }
        if (mc.getSingleplayerServer() == null && config.scenario() == com.modlens.core.benchmark.BenchmarkScenario.WORLD_GEN_STRESS) return false;
        runner.settings.put("server", mc.getSingleplayerServer() == null ? "remote" : "integrated");
        runner.settings.put("graphics", mc.options.graphicsMode().get().name());
        runner.settings.put("renderDistance", mc.options.renderDistance().get().toString());
        runner.settings.put("simulationDistance", mc.options.simulationDistance().get().toString());
        runner.settings.put("fpsCap", mc.options.framerateLimit().get().toString());
        runner.settings.put("vsync", mc.options.enableVsync().get().toString());
        runner.settings.put("resolution", mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight());
        runner.settings.put("resourcePacks", mc.getResourcePackRepository().getSelectedIds().toString());
        LocalPlayer p = mc.player;
        this.originalX = p.getX();
        this.originalY = p.getY();
        this.originalZ = p.getZ();
        this.originalYaw = p.getYRot();
        this.originalPitch = p.getXRot();
        this.hasOriginalPosition = true;

        // Determine anchor point
        if (config.customAnchorX() != null) {
            runner.startX = config.customAnchorX();
            runner.startY = config.customAnchorY() != null ? config.customAnchorY() : p.getY();
            runner.startZ = config.customAnchorZ() != null ? config.customAnchorZ() : p.getZ();
            runner.startYaw = config.customAnchorYaw() != null ? config.customAnchorYaw() : 0.0f;
            runner.startPitch = config.customAnchorPitch() != null ? config.customAnchorPitch() : 0.0f;
        } else {
            runner.startX = Math.floor(p.getX()) + 0.5;
            runner.startY = Math.floor(p.getY());
            runner.startZ = Math.floor(p.getZ()) + 0.5;
            // Standardize: Look along positive Z (0.0°) with level horizon (0.0°) for 1:1 view frustum
            runner.startYaw = 0.0f;
            runner.startPitch = 0.0f;
        }

        runner.startLocation = String.format("X: %.0f, Y: %.0f, Z: %.0f (Yaw: %.0f°)", runner.startX, runner.startY, runner.startZ, runner.startYaw);

        // Teleport player to start anchor immediately
        p.setPos(runner.startX, runner.startY, runner.startZ);
        p.setYRot(runner.startYaw);
        p.setXRot(runner.startPitch);
        p.setDeltaMovement(0, 0, 0);

        // Waypoint flight trajectory along looking direction
        double rad = Math.toRadians(runner.startYaw);
        double dist = config.flightDistanceBlocks();
        runner.endX = runner.startX - Math.sin(rad) * dist;
        runner.endY = runner.startY;
        runner.endZ = runner.startZ + Math.cos(rad) * dist;

        runner.dimension = mc.level.dimension().location().toString();
        return true;
    }

    @Override
    public void move(BenchmarkConfig config) {
        var player = Minecraft.getInstance().player;
        if (player == null) { runner.cancelBenchmark(); return; }
        switch (config.scenario()) {
            case FLIGHT_WAYPOINT -> driveWaypointFlight(player, config);
            case IDLE_STATIONARY -> {
                player.setPos(runner.startX, runner.startY, runner.startZ);
                player.setYRot(runner.startYaw);
                player.setXRot(runner.startPitch);
                player.setDeltaMovement(0, 0, 0);
            }
        }
    }

    private void driveWaypointFlight(LocalPlayer player, BenchmarkConfig config) {
        if (runner.getState() == BenchmarkState.MEASURING) {
            double progress = (System.nanoTime() - runner.measurementStart) / (1e9 * config.testDurationSec());
            progress = Math.max(0.0, Math.min(1.0, progress));

            double currentX = runner.startX + progress * (runner.endX - runner.startX);
            double currentY = runner.startY;
            double currentZ = runner.startZ + progress * (runner.endZ - runner.startZ);

            player.setPos(currentX, currentY, currentZ);
            player.setDeltaMovement(0, 0, 0);
            player.setYRot(runner.startYaw);
            player.setXRot(runner.startPitch);
        }
    }

    public void restore() {
        if (hasOriginalPosition) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.player != null) {
                mc.player.setPos(originalX, originalY, originalZ);
                mc.player.setYRot(originalYaw);
                mc.player.setXRot(originalPitch);
                mc.player.setDeltaMovement(0, 0, 0);
            }
        }
    }

}
