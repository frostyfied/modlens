package com.modlens.core.startup;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Complete startup and loading diagnostic report.
 *
 * @param jvmStartEpochMs      exact process start timestamp from RuntimeMXBean
 * @param mainMenuReadyEpochMs timestamp when TitleScreen first rendered
 * @param totalBootDurationMs  wall-clock duration from process start to main menu in milliseconds
 * @param phases               measured timing for each major startup phase
 * @param modContributions     ranked list of mod CPU contributions during loading
 */
public record StartupReport(
        long jvmStartEpochMs,
        long mainMenuReadyEpochMs,
        long totalBootDurationMs,
        List<StartupPhaseTiming> phases,
        List<ModStartupContribution> modContributions
) {
    public StartupReport {
        phases = phases == null ? Collections.emptyList() : List.copyOf(phases);
        modContributions = modContributions == null ? Collections.emptyList() : List.copyOf(modContributions);
        if (totalBootDurationMs <= 0 && mainMenuReadyEpochMs > jvmStartEpochMs) {
            totalBootDurationMs = mainMenuReadyEpochMs - jvmStartEpochMs;
        }
    }

    /**
     * Returns the slowest third-party mod by CPU consumption during startup.
     */
    public Optional<ModStartupContribution> getSlowestMod() {
        for (ModStartupContribution mod : modContributions) {
            if (!"minecraft".equalsIgnoreCase(mod.modId()) &&
                !"forge".equalsIgnoreCase(mod.modId()) &&
                !"neoforge".equalsIgnoreCase(mod.modId()) &&
                !"jvm".equalsIgnoreCase(mod.modId()) &&
                !"other".equalsIgnoreCase(mod.modId())) {
                return Optional.of(mod);
            }
        }
        return Optional.empty();
    }
}
