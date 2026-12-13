package com.modlens.desktop.discovery;

import com.modlens.core.protocol.JsonCodec;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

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
                Paths.get("forge/run/modlens-session.json"),
                Paths.get("../forge/run/modlens-session.json"),
                Paths.get("neoforge/run/modlens-session.json"),
                Paths.get("../neoforge/run/modlens-session.json")
        );
        for (Path p : directPaths) {
            readActiveSession(p).ifPresent(found::add);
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
        String appData = System.getenv("APPDATA");
        String userProfile = System.getProperty("user.home");
        List<Path> instanceRoots = new ArrayList<>(prismInstanceRoots(appData, userProfile, System.getenv("SCOOP"),
                System.getenv("SCOOP_GLOBAL"), System.getenv("PATH")));

        // Windows Paths
        if (appData != null) {
            // Standard .minecraft
            checkSessionInDir(Paths.get(appData, ".minecraft"), accumulator);
            // Modrinth App
            instanceRoots.add(Paths.get(appData, "com.modrinth.theseus", "profiles"));
        }

        if (userProfile != null) {
            // CurseForge
            instanceRoots.add(Paths.get(userProfile, "curseforge", "minecraft", "Instances"));
            checkSessionInDir(Paths.get(userProfile, ".minecraft"), accumulator);
        }

        // Scan instance subdirectories
        for (Path root : instanceRoots) {
            if (Files.isDirectory(root)) {
                try (var stream = Files.list(root)) {
                    stream.filter(Files::isDirectory).forEach(instDir -> {
                        // In Prism, the gameDir is usually <instance>/minecraft
                        checkSessionInDir(instDir.resolve("minecraft"), accumulator);
                        checkSessionInDir(instDir.resolve(".minecraft"), accumulator);
                        // Some launchers use the instance dir directly
                        checkSessionInDir(instDir, accumulator);
                    });
                } catch (IOException ignored) {}
            }
        }
    }

    private static void checkSessionInDir(Path dir, List<DiscoveredSession> accumulator) {
        readActiveSession(dir.resolve("modlens-session.json")).ifPresent(accumulator::add);
    }

    /** Reads an active session from a session file, game directory, or launcher instance directory. */
    public static Optional<DiscoveredSession> readActiveSession(Path path) {
        if (path == null) return Optional.empty();
        Optional<DiscoveredSession> session = readSessionFile(path).filter(InstanceDiscovery::isActive);
        if (session.isPresent() || !Files.isDirectory(path)) return session;
        return readSessionFile(path.resolve("minecraft")).filter(InstanceDiscovery::isActive)
                .or(() -> readSessionFile(path.resolve(".minecraft")).filter(InstanceDiscovery::isActive));
    }

    private static boolean isActive(DiscoveredSession session) {
        if (session.pid() <= 0) return false;
        return ProcessHandle.of(session.pid())
                .filter(ProcessHandle::isAlive)
                .filter(process -> process.info().startInstant()
                        .map(start -> start.toEpochMilli() <= session.startedAtEpochMs())
                        .orElse(true))
                .isPresent();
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
                Paths.get("forge/run/mods"),
                Paths.get("../forge/run/mods"),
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
        for (Path prismRoot : prismInstanceRoots(appData, userProfile, System.getenv("SCOOP"),
                System.getenv("SCOOP_GLOBAL"), System.getenv("PATH"))) {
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

    static Set<Path> prismInstanceRoots(String appData, String userHome, String scoop, String scoopGlobal, String path) {
        Set<Path> dataDirs = new LinkedHashSet<>();
        if (appData != null) dataDirs.add(Path.of(appData, "PrismLauncher"));
        if (userHome != null) {
            dataDirs.add(Path.of(userHome, ".local", "share", "PrismLauncher"));
            dataDirs.add(Path.of(userHome, "Library", "Application Support", "PrismLauncher"));
        }

        Set<Path> scoopRoots = new LinkedHashSet<>();
        if (userHome != null) scoopRoots.add(Path.of(userHome, "scoop"));
        if (scoop != null && !scoop.isBlank()) scoopRoots.add(Path.of(scoop));
        if (scoopGlobal != null && !scoopGlobal.isBlank()) scoopRoots.add(Path.of(scoopGlobal));
        if (path != null) {
            for (String entry : path.split(File.pathSeparator)) {
                try {
                    Path dir = Path.of(entry.strip().replace("\"", ""));
                    if (dir.getParent() != null && dir.getFileName().toString().equalsIgnoreCase("shims")) {
                        scoopRoots.add(dir.getParent());
                    }
                } catch (java.nio.file.InvalidPathException ignored) {
                    // An invalid PATH entry cannot contain a launcher.
                }
            }
        }
        for (Path root : scoopRoots) {
            dataDirs.add(root.resolve("apps/prismlauncher/current"));
        }

        Set<Path> instanceRoots = new LinkedHashSet<>();
        for (Path dir : dataDirs) {
            instanceRoots.add(prismInstanceDirectory(dir).toAbsolutePath().normalize());
        }
        return instanceRoots;
    }

    private static Path prismInstanceDirectory(Path dataDir) {
        Path config = dataDir.resolve("prismlauncher.cfg");
        if (Files.isRegularFile(config)) {
            try (var lines = Files.lines(config)) {
                return lines.map(String::strip).filter(line -> line.startsWith("InstanceDir="))
                        .map(line -> line.substring("InstanceDir=".length()).strip())
                        .filter(value -> !value.isEmpty()).findFirst().map(dataDir::resolve)
                        .orElse(dataDir.resolve("instances"));
            } catch (IOException | java.io.UncheckedIOException | java.nio.file.InvalidPathException ignored) {
                // Fall back to the default if Prism's configured path cannot be read.
            }
        }
        return dataDir.resolve("instances");
    }

    private static void scanInstanceSubdirs(Path root, String launcherName, List<DiscoveredInstance> accumulator, java.util.Set<Path> seen) {
        if (!Files.isDirectory(root)) return;
        try (var stream = Files.list(root)) {
            stream.filter(Files::isDirectory).forEach(instDir -> {
                String instName = instDir.getFileName().toString();
                for (String subdir : List.of("minecraft/mods", ".minecraft/mods", "mods")) {
                    Path abs = instDir.resolve(subdir).toAbsolutePath().normalize();
                    if (Files.isDirectory(abs)) {
                        if (!seen.add(abs)) return;
                        accumulator.add(new DiscoveredInstance(instName, abs, launcherName));
                        return;
                    }
                }
            });
        } catch (IOException ignored) {}
    }
}
