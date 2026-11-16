package com.modlens.core.startup;

/**
 * Standard phases of the Minecraft loading and startup process.
 */
public enum StartupPhase {
    JVM_BOOTSTRAP("JVM Bootstrap & Classloading", "Process spawn until Modlens initialization"),
    MOD_CONSTRUCTION("Mod Discovery & Construction", "Mod scanning, dependency sorting, and constructor execution"),
    COMMON_SETUP("Common Lifecycle & Registries", "Block, item, and entity registries and FML common setup"),
    CLIENT_RESOURCE_LOAD("Textures, Models & Shaders", "Client setup, resource reload, texture stitching, and model baking"),
    MAIN_MENU_READY("Title Screen Ready", "Main menu rendering and player input ready");

    private final String displayName;
    private final String description;

    StartupPhase(String displayName, String description) {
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
