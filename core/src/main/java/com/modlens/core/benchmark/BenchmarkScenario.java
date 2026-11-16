package com.modlens.core.benchmark;

/**
 * Standard benchmark scenario types supported by Modlens.
 */
public enum BenchmarkScenario {
    IDLE_STATIONARY("Stationary Simulation Baseline", "Fixed camera and player position to evaluate baseline tick rhythm and render overhead without movement bias"),
    FLIGHT_WAYPOINT("Automated Waypoint Flight", "Camera travels smoothly along a fixed 3D trajectory to evaluate chunk loading and visual rendering"),
    WORLD_GEN_STRESS("World Generation Stress", "Automated chunk radius pre-generation to evaluate generation throughput and worker thread backlog"),
    MANUAL_FREEPLAY("Manual Custom Gameplay", "Player-driven gameplay recording over a fixed time duration");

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
