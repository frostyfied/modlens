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
            long startedAtEpochMs,
            String sessionFilePath
    ) {
        public DiscoveredSession(
                String sessionId,
                String authToken,
                int port,
                String minecraftVersion,
                String loader,
                long pid,
                long startedAtEpochMs
        ) {
            this(sessionId, authToken, port, minecraftVersion, loader, pid, startedAtEpochMs, null);
        }

        public DiscoveredSession withSessionFilePath(Path path) {
            return new DiscoveredSession(
                    sessionId,
                    authToken,
                    port,
                    minecraftVersion,
                    loader,
                    pid,
                    startedAtEpochMs,
                    path != null ? path.toAbsolutePath().toString() : null
            );
        }

        public Path getGameDirectory() {
            if (sessionFilePath == null) return null;
            Path p = Paths.get(sessionFilePath);
            return Files.isDirectory(p) ? p : p.getParent();
        }

        public Path getModsDirectory() {
            Path gameDir = getGameDirectory();
            return gameDir != null ? gameDir.resolve("mods") : null;
        }
    }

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
            if (session != null) {
                session = session.withSessionFilePath(path);
            }
            return Optional.ofNullable(session);
        } catch (IOException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * Scans known launcher and workspace paths to discover available Minecraft instances with mods folders.
     */
    public static List<DiscoveredInstance> findKnownInstances() {
        List<DiscoveredInstance> results = new ArrayList<>();
        java.util.Set<Path> seen = new java.util.HashSet<>();

        // 1. Workspace run folders
        List<Path> devMods = List.of(
                Paths.get("run/mods"),
                Paths.get("neoforge/run/mods"),
                Paths.get("../neoforge/run/mods")
        );
        for (Path p : devMods) {
            if (Files.isDirectory(p)) {
                Path abs = p.toAbsolutePath().normalize();
                if (seen.add(abs)) {
                    results.add(new DiscoveredInstance("Local Workspace (" + p.toString() + ")", abs, "Dev Run"));
                }
            }
        }

        String appData = System.getenv("APPDATA");
        String userProfile = System.getProperty("user.home");

        // 2. Prism Launcher instances
        List<Path> prismRoots = new ArrayList<>();
        if (appData != null) {
            prismRoots.add(Paths.get(appData, "PrismLauncher", "instances"));
        }
        if (userProfile != null) {
            prismRoots.add(Paths.get(userProfile, ".local", "share", "PrismLauncher", "instances"));
            prismRoots.add(Paths.get(userProfile, "Library", "Application Support", "PrismLauncher", "instances"));
        }
        for (Path prismRoot : prismRoots) {
            scanInstanceSubdirs(prismRoot, "Prism Launcher", results, seen);
        }

        // 3. CurseForge instances
        if (userProfile != null) {
            Path cfRoot = Paths.get(userProfile, "curseforge", "minecraft", "Instances");
            scanInstanceSubdirs(cfRoot, "CurseForge", results, seen);
        }

        // 4. Modrinth App profiles
        if (appData != null) {
            Path modrinthRoot = Paths.get(appData, "com.modrinth.theseus", "profiles");
            scanInstanceSubdirs(modrinthRoot, "Modrinth", results, seen);
        }

        // 5. Default .minecraft
        List<Path> dotMinecraftList = new ArrayList<>();
        if (appData != null) {
            dotMinecraftList.add(Paths.get(appData, ".minecraft", "mods"));
        }
        if (userProfile != null) {
            dotMinecraftList.add(Paths.get(userProfile, ".minecraft", "mods"));
        }
        for (Path mcMods : dotMinecraftList) {
            if (Files.isDirectory(mcMods)) {
                Path abs = mcMods.toAbsolutePath().normalize();
                if (seen.add(abs)) {
                    results.add(new DiscoveredInstance(".minecraft (Default)", abs, "Vanilla Launcher"));
                }
            }
        }

        return results;
    }

    private static void scanInstanceSubdirs(Path root, String launcherName, List<DiscoveredInstance> accumulator, java.util.Set<Path> seen) {
        if (!Files.isDirectory(root)) return;
        try (var stream = Files.list(root)) {
            stream.filter(Files::isDirectory).forEach(instDir -> {
                String instName = instDir.getFileName().toString();
                // Check <instDir>/minecraft/mods (Prism standard)
                Path prismMods = instDir.resolve("minecraft").resolve("mods");
                if (Files.isDirectory(prismMods)) {
                    Path abs = prismMods.toAbsolutePath().normalize();
                    if (seen.add(abs)) {
                        accumulator.add(new DiscoveredInstance(instName, abs, launcherName));
                        return;
                    }
                }
                // Check direct <instDir>/mods
                Path directMods = instDir.resolve("mods");
                if (Files.isDirectory(directMods)) {
                    Path abs = directMods.toAbsolutePath().normalize();
                    if (seen.add(abs)) {
                        accumulator.add(new DiscoveredInstance(instName, abs, launcherName));
                    }
                }
            });
        } catch (IOException ignored) {}
    }
}
