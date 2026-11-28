package com.modlens.desktop.mods;

/**
 * Result of a single mod file toggle or enable/disable operation.
 */
public record ModToggleResult(
        boolean success,
        String message,
        ModFileEntry updatedEntry
) {
    public static ModToggleResult success(String message, ModFileEntry entry) {
        return new ModToggleResult(true, message, entry);
    }

    public static ModToggleResult failure(String message) {
        return new ModToggleResult(false, message, null);
    }
}
