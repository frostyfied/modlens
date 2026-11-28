package com.modlens.core.startup;

/**
 * Standard phases of the Minecraft loading and startup process.
 */
public enum StartupPhase {
    JVM_BOOTSTRAP("JVM Bootstrap & Classloading", "Process spawn until Modlens initialization"),
    MOD_CONSTRUCTION("Mod initialization to common setup", "Elapsed time between observed lifecycle events"),
    COMMON_SETUP("Common setup to client setup", "Elapsed time between setup callbacks"),
    CLIENT_RESOURCE_LOAD("Client setup to title screen", "Elapsed time until the title screen opens"),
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
