package com.modlens.core.model;

/**
 * High-level categories for diagnostic findings.
 * Keeps performance areas distinct in both analysis and user presentation.
 */
public enum DiagnosticCategory {
    SERVER_TICK("Server Tick & Simulation", "Server tick loops, entity ticking, and simulation performance"),
    CLIENT_FRAMETIME("Client Rendering & FPS", "Frame rates, rendering stutters, and visual smoothness"),
    MEMORY_AND_GC("Memory & Garbage Collection", "Heap allocation, memory pressure, and GC pause durations"),
    MOD_HOTSPOT("Mod CPU Hotspots", "Disproportionate CPU execution time consumed by mod code"),
    WORLD_GEN("World Generation & Chunks", "Chunk loading, saving, terrain and structure generation"),
    STARTUP("Game Startup & Loading", "Modpack initialization, classloading, and asset baking duration");

    private final String displayName;
    private final String description;

    DiagnosticCategory(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }
}
