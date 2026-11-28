package com.modlens.desktop.mods;

import com.modlens.desktop.client.ModlensClient;
import com.modlens.desktop.discovery.InstanceDiscovery;
import com.modlens.desktop.storage.DatabaseManager;
import com.modlens.desktop.storage.ModStateRecord;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import java.util.*;
import java.util.stream.Stream;

/**
 * Manages scanning, enabling, and disabling of Minecraft mod JAR files on disk.
 * Enforces process safety checks so mods cannot be modified while Minecraft is running.
 */
public final class ModFileManager {

    private ModFileManager() {}

    /**
     * Checks whether Minecraft is currently running via active WebSocket IPC or OS process PID.
     */
    public static boolean isMinecraftRunning(InstanceDiscovery.DiscoveredSession session, ModlensClient client) {
        // 1. WebSocket IPC connection check
        if (client != null && client.isOpen() && client.isAuthenticated()) {
            return true;
        }

        // 2. OS Process PID check
        if (session != null && session.pid() > 0) {
            try {
                Optional<ProcessHandle> handle = ProcessHandle.of(session.pid());
                if (handle.isPresent() && handle.get().isAlive()) {
                    return true;
                }
            } catch (Exception ignored) {}
        }

        return false;
    }

    /**
     * Returns a human-readable safety lock status message.
     */
    public static String getLockStatusText(boolean isRunning, InstanceDiscovery.DiscoveredSession session) {
        if (isRunning) {
            String pidStr = (session != null && session.pid() > 0) ? " (PID " + session.pid() + ")" : "";
            return "🔒 LOCKED: Minecraft is running" + pidStr + " — Mod modifications disabled for safety.";
        } else {
            return "🔓 UNLOCKED: Minecraft is not running — Safe to enable or disable mods.";
        }
    }

    /**
     * Scans a directory for all mod files (.jar and .jar.disabled) and joins with persistent state history.
     */
    public static List<ModFileEntry> scanMods(Path modsDir, DatabaseManager db) {
        if (modsDir == null || !Files.isDirectory(modsDir)) {
            return Collections.emptyList();
        }

        String instanceDirKey = modsDir.toAbsolutePath().normalize().toString();
        Map<String, ModStateRecord> history = (db != null) ? db.getModStateHistory(instanceDirKey) : Collections.emptyMap();
        List<ModFileEntry> entries = new ArrayList<>();

        try (Stream<Path> stream = Files.list(modsDir)) {
            stream.filter(Files::isRegularFile).forEach(path -> {
                String fileName = path.getFileName().toString();
                boolean isEnabled = false;
                String baseName = null;

                if (fileName.endsWith(".jar")) {
                    isEnabled = true;
                    baseName = fileName.substring(0, fileName.length() - 4);
                } else if (fileName.endsWith(".jar.disabled")) {
                    isEnabled = false;
                    baseName = fileName.substring(0, fileName.length() - 13);
                }

                if (baseName != null) {
                    long size = 0;
                    long modified = 0;
                    try {
                        size = Files.size(path);
                        modified = Files.getLastModifiedTime(path).toMillis();
                    } catch (IOException ignored) {}

                    ModStateRecord record = history.get(baseName);
                    long lastDisabled = 0L;
                    long lastEnabled = 0L;

                    if (record != null) {
                        lastDisabled = record.lastDisabledAtMs();
                        lastEnabled = record.lastEnabledAtMs();
                    } else if (!isEnabled) {
                        // File is already disabled on disk but not yet in DB; fallback to file modified timestamp
                        lastDisabled = modified;
                    }

                    entries.add(new ModFileEntry(
                            fileName,
                            baseName,
                            path,
                            isEnabled,
                            size,
                            modified,
                            lastDisabled,
                            lastEnabled
                    ));
                }
            });
        } catch (IOException e) {
            e.printStackTrace();
        }

        entries.sort(Comparator.comparing(m -> m.baseName().toLowerCase()));
        return entries;
    }

    /**
     * Toggles a single mod file between enabled (.jar) and disabled (.jar.disabled).
     */
    public static ModToggleResult toggleMod(ModFileEntry mod, DatabaseManager db, boolean isMinecraftRunning) {
        Objects.requireNonNull(mod, "mod cannot be null");

        // 1. Process safety check
        if (isMinecraftRunning) {
            return ModToggleResult.failure("Cannot toggle mod: Minecraft is currently running! Please close Minecraft first.");
        }

        // 2. Modlens self-protection
        if (mod.isEnabled() && mod.isModlens()) {
            return ModToggleResult.failure("Cannot disable Modlens: Modlens is required for performance profiling and diagnostics.");
        }

        Path source = mod.path();
        if (!Files.exists(source)) {
            return ModToggleResult.failure("Mod file not found: " + source.getFileName());
        }

        boolean willEnable = !mod.isEnabled();
        String newFileName = willEnable ? (mod.baseName() + ".jar") : (mod.baseName() + ".jar.disabled");
        Path target = source.resolveSibling(newFileName);

        if (Files.exists(target)) {
            return ModToggleResult.failure("Target file already exists: " + newFileName);
        }

        try {
            Files.move(source, target);
        } catch (IOException e) {
            return ModToggleResult.failure("Failed to rename mod file: " + e.getMessage());
        }

        long now = System.currentTimeMillis();
        long lastDisabled = willEnable ? mod.lastDisabledEpochMs() : now;
        long lastEnabled = willEnable ? now : mod.lastEnabledEpochMs();
        long modified = now;
        try {
            modified = Files.getLastModifiedTime(target).toMillis();
        } catch (IOException ignored) {}

        if (db != null) {
            String instanceDirKey = target.getParent().toAbsolutePath().normalize().toString();
            db.recordModState(instanceDirKey, mod.baseName(), newFileName, willEnable, now);
        }

        ModFileEntry updated = new ModFileEntry(
                newFileName,
                mod.baseName(),
                target,
                willEnable,
                mod.fileSizeBytes(),
                modified,
                lastDisabled,
                lastEnabled
        );

        return ModToggleResult.success((willEnable ? "Enabled: " : "Disabled: ") + mod.baseName(), updated);
    }

    /**
     * Sets the enabled state of a mod to a specific boolean value.
     */
    public static ModToggleResult setModEnabled(ModFileEntry mod, boolean enable, DatabaseManager db, boolean isMinecraftRunning) {
        if (mod.isEnabled() == enable) {
            return ModToggleResult.success("Mod is already " + (enable ? "enabled" : "disabled"), mod);
        }
        return toggleMod(mod, db, isMinecraftRunning);
    }

    /**
     * Batch enables or disables a list of mods.
     */
    public static BatchToggleResult setAllEnabled(List<ModFileEntry> mods, boolean enable, DatabaseManager db, boolean isMinecraftRunning) {
        if (isMinecraftRunning) {
            return new BatchToggleResult(mods.size(), 0, mods.size(), "Cannot toggle mods: Minecraft is currently running!");
        }

        int success = 0;
        int failed = 0;
        for (ModFileEntry mod : mods) {
            if (mod.isEnabled() == enable) {
                // Already in desired state
                continue;
            }
            if (!enable && mod.isModlens()) {
                // Skip Modlens
                continue;
            }

            ModToggleResult res = toggleMod(mod, db, false);
            if (res.success()) {
                success++;
            } else {
                failed++;
            }
        }

        String msg = String.format("%s %d mod(s)%s",
                enable ? "Enabled" : "Disabled",
                success,
                failed > 0 ? " (" + failed + " failed)" : "");
        return new BatchToggleResult(mods.size(), success, failed, msg);
    }
}
