package com.modlens.core.model;

import java.util.Objects;

/**
 * Metadata descriptor for an installed mod in the Minecraft environment.
 *
 * @param modId       unique mod identifier
 * @param displayName human-readable display name
 * @param version     semantic or display version string
 */
public record ModInfo(String modId, String displayName, String version) {
    public ModInfo {
        Objects.requireNonNull(modId, "modId cannot be null");
        Objects.requireNonNull(displayName, "displayName cannot be null");
        Objects.requireNonNull(version, "version cannot be null");
        if (modId.isBlank()) throw new IllegalArgumentException("modId cannot be blank");
    }
}
