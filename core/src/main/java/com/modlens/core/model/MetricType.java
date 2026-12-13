package com.modlens.core.model;

/**
 * Standard performance and resource metric types tracked by Modlens.
 */
public enum MetricType {
    FPS("Frame rate", "fps"),
    FRAME_TIME_NS("Frame time", "ns"),
    TICK_TIME_MS("Server tick time", "ms"),
    HEAP_USED_BYTES("Memory used", "bytes"),
    HEAP_MAX_BYTES("Memory maximum", "bytes"),
    LOADED_CHUNKS("Loaded chunks", "count"),
    ENTITY_COUNT("Entities", "count"),
    CHUNK_GEN_COUNT("Chunks generated", "chunks"),
    CHUNK_LOAD_COUNT("Chunks loaded from disk", "chunks"),
    CHUNK_SAVE_COUNT("Chunks saved to disk", "chunks"),
    CHUNK_PENDING_TASKS("Chunk tasks waiting", "tasks");

    private final String displayName;
    private final String unit;

    MetricType(String displayName, String unit) {
        this.displayName = displayName;
        this.unit = unit;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getUnit() {
        return unit;
    }
}
