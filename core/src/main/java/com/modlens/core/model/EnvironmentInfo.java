package com.modlens.core.model;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Metadata capturing the execution runtime environment of a Modlens session.
 *
 * @param minecraftVersion the Minecraft release version (e.g. "1.21.1")
 * @param loaderName       the loader name (e.g. "NeoForge", "Fabric")
 * @param loaderVersion    the version of the loader
 * @param modVersion       the version of the Modlens mod
 * @param javaVersion      the Java runtime version (e.g. "21.0.10")
 * @param osName           the operating system name
 * @param installedMods    immutable list of detected mods
 */
public record EnvironmentInfo(
        String minecraftVersion,
        String loaderName,
        String loaderVersion,
        String modVersion,
        String javaVersion,
        String osName,
        List<ModInfo> installedMods
) {

    public EnvironmentInfo {
        Objects.requireNonNull(minecraftVersion, "minecraftVersion cannot be null");
        Objects.requireNonNull(loaderName, "loaderName cannot be null");
        Objects.requireNonNull(loaderVersion, "loaderVersion cannot be null");
        Objects.requireNonNull(modVersion, "modVersion cannot be null");
        Objects.requireNonNull(javaVersion, "javaVersion cannot be null");
        Objects.requireNonNull(osName, "osName cannot be null");
        installedMods = installedMods == null ? Collections.emptyList() : List.copyOf(installedMods);

        if (minecraftVersion.isBlank()) throw new IllegalArgumentException("minecraftVersion cannot be blank");
        if (loaderName.isBlank()) throw new IllegalArgumentException("loaderName cannot be blank");
        if (loaderVersion.isBlank()) throw new IllegalArgumentException("loaderVersion cannot be blank");
        if (modVersion.isBlank()) throw new IllegalArgumentException("modVersion cannot be blank");
    }

    public EnvironmentInfo(
            String minecraftVersion,
            String loaderName,
            String loaderVersion,
            String modVersion,
            String javaVersion,
            String osName
    ) {
        this(minecraftVersion, loaderName, loaderVersion, modVersion, javaVersion, osName, Collections.emptyList());
    }

    public static EnvironmentInfo createCurrent(String minecraftVersion, String loaderName, String loaderVersion, String modVersion) {
        return createCurrent(minecraftVersion, loaderName, loaderVersion, modVersion, Collections.emptyList());
    }

    public static EnvironmentInfo createCurrent(
            String minecraftVersion,
            String loaderName,
            String loaderVersion,
            String modVersion,
            List<ModInfo> installedMods
    ) {
        String javaVersion = System.getProperty("java.version", "unknown");
        String osName = System.getProperty("os.name", "unknown");
        return new EnvironmentInfo(minecraftVersion, loaderName, loaderVersion, modVersion, javaVersion, osName, installedMods);
    }
}
