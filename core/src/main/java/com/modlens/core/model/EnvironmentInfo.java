package com.modlens.core.model;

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
 */
public record EnvironmentInfo(
        String minecraftVersion,
        String loaderName,
        String loaderVersion,
        String modVersion,
        String javaVersion,
        String osName
) {

    public EnvironmentInfo {
        Objects.requireNonNull(minecraftVersion, "minecraftVersion cannot be null");
        Objects.requireNonNull(loaderName, "loaderName cannot be null");
        Objects.requireNonNull(loaderVersion, "loaderVersion cannot be null");
        Objects.requireNonNull(modVersion, "modVersion cannot be null");
        Objects.requireNonNull(javaVersion, "javaVersion cannot be null");
        Objects.requireNonNull(osName, "osName cannot be null");

        if (minecraftVersion.isBlank()) throw new IllegalArgumentException("minecraftVersion cannot be blank");
        if (loaderName.isBlank()) throw new IllegalArgumentException("loaderName cannot be blank");
        if (loaderVersion.isBlank()) throw new IllegalArgumentException("loaderVersion cannot be blank");
        if (modVersion.isBlank()) throw new IllegalArgumentException("modVersion cannot be blank");
    }

    /**
     * Resolves the current system's Java version and OS name with placeholder mod/loader versions.
     */
    public static EnvironmentInfo createCurrent(String minecraftVersion, String loaderName, String loaderVersion, String modVersion) {
        String javaVersion = System.getProperty("java.version", "unknown");
        String osName = System.getProperty("os.name", "unknown");
        return new EnvironmentInfo(minecraftVersion, loaderName, loaderVersion, modVersion, javaVersion, osName);
    }
}
