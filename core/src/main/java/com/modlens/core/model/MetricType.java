package com.modlens.core.model;

/**
 * Standard performance and resource metric types tracked by Modlens.
 */
public enum MetricType {
    FPS("Frames Per Second", "fps"),
    FRAME_TIME_NS("Frame Render Duration", "ns"),
    TICK_TIME_MS("Server Tick Duration (MSPT)", "ms"),
    HEAP_USED_BYTES("JVM Heap Memory Used", "bytes"),
    HEAP_MAX_BYTES("JVM Heap Maximum Allocatable", "bytes"),
    LOADED_CHUNKS("Loaded Chunk Count", "count"),
    ENTITY_COUNT("Active Entity Count", "count"),
    CHUNK_GEN_COUNT("Newly Generated Chunks", "chunks"),
    CHUNK_LOAD_COUNT("Loaded from Storage Chunks", "chunks"),
    CHUNK_SAVE_COUNT("Saved to Disk Chunks", "chunks"),
    CHUNK_PENDING_TASKS("Pending Chunk Tasks Queue", "tasks");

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
