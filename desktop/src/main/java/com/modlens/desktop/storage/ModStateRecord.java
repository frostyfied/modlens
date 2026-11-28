package com.modlens.desktop.storage;

/**
 * Historical record of a mod's enabled/disabled state and timestamps for an instance.
 */
public record ModStateRecord(
        String instanceDir,
        String baseName,
        String fileName,
        boolean isEnabled,
        long lastDisabledAtMs,
        long lastEnabledAtMs
) {}
