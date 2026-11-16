package com.modlens.desktop.discovery;

import com.modlens.core.protocol.JsonCodec;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Discovers active Minecraft game instances by searching for session discovery files across
 * local workspace run folders and popular launcher directories (Prism Launcher, CurseForge, Modrinth, .minecraft).
 */
public final class InstanceDiscovery {

    public record DiscoveredSession(
            String sessionId,
            String authToken,
            int port,
            String minecraftVersion,
            String loader,
            long pid,
            long startedAtEpochMs
    ) {}

    private InstanceDiscovery() {}

    /**
     * Attempts to find an active session discovery file in dev runs and standard launcher locations.
     * If multiple running sessions exist, returns the most recently launched one.
     */
    public static Optional<DiscoveredSession> findActiveSession() {
        List<DiscoveredSession> found = new ArrayList<>();

        // 1. Direct workspace & dev paths
        List<Path> directPaths = List.of(
                Paths.get("modlens-session.json"),
                Paths.get("run/modlens-session.json"),
                Paths.get("neoforge/run/modlens-session.json"),
                Paths.get("../neoforge/run/modlens-session.json")
        );
        for (Path p : directPaths) {
            readSessionFile(p).ifPresent(found::add);
        }

        // 2. Scan standard launcher directories
        scanLauncherDirectories(found);

        if (found.isEmpty()) {
            return Optional.empty();
        }

        // Return the most recently started active session
        found.sort(Comparator.comparingLong(DiscoveredSession::startedAtEpochMs).reversed());
        return Optional.of(found.get(0));
    }

    private static void scanLauncherDirectories(List<DiscoveredSession> accumulator) {
        List<Path> instanceRoots = new ArrayList<>();

        String appData = System.getenv("APPDATA");
        String userProfile = System.getProperty("user.home");

        // Windows Paths
        if (appData != null) {
            // Prism Launcher
            instanceRoots.add(Paths.get(appData, "PrismLauncher", "instances"));
            // Standard .minecraft
            checkSessionInDir(Paths.get(appData, ".minecraft"), accumulator);
            // Modrinth App
            instanceRoots.add(Paths.get(appData, "com.modrinth.theseus", "profiles"));
        }

        if (userProfile != null) {
            // CurseForge
            instanceRoots.add(Paths.get(userProfile, "curseforge", "minecraft", "Instances"));
            // Linux / macOS Prism
            instanceRoots.add(Paths.get(userProfile, ".local", "share", "PrismLauncher", "instances"));
            instanceRoots.add(Paths.get(userProfile, "Library", "Application Support", "PrismLauncher", "instances"));
            checkSessionInDir(Paths.get(userProfile, ".minecraft"), accumulator);
        }

        // Scan instance subdirectories
        for (Path root : instanceRoots) {
            if (Files.isDirectory(root)) {
                try (var stream = Files.list(root)) {
                    stream.filter(Files::isDirectory).forEach(instDir -> {
                        // In Prism, the gameDir is usually <instance>/minecraft
                        checkSessionInDir(instDir.resolve("minecraft"), accumulator);
                        // Some launchers use the instance dir directly
                        checkSessionInDir(instDir, accumulator);
                    });
                } catch (IOException ignored) {}
            }
        }
    }

    private static void checkSessionInDir(Path dir, List<DiscoveredSession> accumulator) {
        Path sessionFile = dir.resolve("modlens-session.json");
        readSessionFile(sessionFile).ifPresent(accumulator::add);
    }

    /**
     * Reads and parses a session discovery file from an explicit path (file or directory containing modlens-session.json).
     */
    public static Optional<DiscoveredSession> readSessionFile(Path path) {
        if (path == null) return Optional.empty();

        if (Files.isDirectory(path)) {
            path = path.resolve("modlens-session.json");
        }

        if (!Files.exists(path) || !Files.isRegularFile(path)) {
            return Optional.empty();
        }
        try {
            String json = Files.readString(path);
            DiscoveredSession session = JsonCodec.fromJson(json, DiscoveredSession.class);
            return Optional.ofNullable(session);
        } catch (IOException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
