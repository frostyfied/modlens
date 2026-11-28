package com.modlens.desktop.mods;

/**
 * Result of batch operations such as Enable All or Disable All.
 */
public record BatchToggleResult(
        int totalProcessed,
        int successCount,
        int failedCount,
        String summaryMessage
) {}
