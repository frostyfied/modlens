package com.modlens.core.benchmark;

/**
 * Standard benchmark scenario types supported by Modlens.
 */
public enum BenchmarkScenario {
    IDLE_STATIONARY("Standing still", "Fixed camera and player position to evaluate baseline tick rhythm and render overhead without movement bias"),
    FLIGHT_WAYPOINT("Flight along a fixed route", "Camera travels smoothly along a fixed 3D trajectory to evaluate chunk loading and visual rendering"),
    WORLD_GEN_STRESS("World generation stress", "Request full chunks along a fixed corridor and measure time until each becomes available"),
    MANUAL_FREEPLAY("Free play", "Player-driven gameplay recording over a fixed time duration");

    private final String displayName;
    private final String description;

    BenchmarkScenario(String displayName, String description) {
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
