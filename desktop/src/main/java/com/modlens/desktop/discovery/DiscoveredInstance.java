package com.modlens.desktop.discovery;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Represents a detected Minecraft instance with a mods directory.
 */
public record DiscoveredInstance(
        String name,
        Path modsDirectory,
        String source
) {
    public DiscoveredInstance {
        Objects.requireNonNull(name, "name cannot be null");
        Objects.requireNonNull(modsDirectory, "modsDirectory cannot be null");
        Objects.requireNonNull(source, "source cannot be null");
    }

    @Override
    public String toString() {
        return name + " [" + source + "]";
    }
}
