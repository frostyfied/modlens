package com.modlens.desktop.storage;

/**
 * Historical session record loaded from SQLite persistence.
 */
public record StoredSession(
        String sessionId,
        long startedAtMs,
        long endedAtMs,
        String minecraftVersion,
        String loader,
        String loaderVersion,
        int modCount,
        double avgFps,
        double avgMspt,
        double peakHeapMb,
        long totalBootDurationMs
) {}
