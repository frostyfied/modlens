package com.modlens.desktop.mods;

import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Objects;

/**
 * Represents a mod file on disk (.jar or .jar.disabled) along with its metadata and state history.
 */
public record ModFileEntry(
        String fileName,
        String baseName,
        Path path,
        boolean isEnabled,
        long fileSizeBytes,
        long lastModifiedEpochMs,
        long lastDisabledEpochMs,
        long lastEnabledEpochMs
) {
    private static final SimpleDateFormat DATE_FORMAT = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    public ModFileEntry {
        Objects.requireNonNull(fileName, "fileName cannot be null");
        Objects.requireNonNull(baseName, "baseName cannot be null");
        Objects.requireNonNull(path, "path cannot be null");
    }

    public boolean isModlens() {
        String lower = baseName.toLowerCase();
        return lower.startsWith("modlens") || lower.contains("modlens");
    }

    public String formattedSize() {
        if (fileSizeBytes < 1024) {
            return fileSizeBytes + " B";
        } else if (fileSizeBytes < 1024 * 1024) {
            return String.format("%.1f KB", fileSizeBytes / 1024.0);
        } else {
            return String.format("%.2f MB", fileSizeBytes / (1024.0 * 1024.0));
        }
    }

    public synchronized String formattedLastDisabled() {
        if (lastDisabledEpochMs <= 0) {
            return "Never";
        }
        return DATE_FORMAT.format(new Date(lastDisabledEpochMs));
    }

    public synchronized String formattedLastModified() {
        if (lastModifiedEpochMs <= 0) {
            return "Unknown";
        }
        return DATE_FORMAT.format(new Date(lastModifiedEpochMs));
    }

    public String statusLabel() {
        return isEnabled ? "Enabled" : "Disabled";
    }
}
