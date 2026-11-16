package com.modlens.core.startup;

import java.util.Objects;

/**
 * Attributed CPU and duration contribution for a specific mod during startup.
 *
 * @param modId            unique mod identifier
 * @param displayName      mod display name
 * @param cpuSampleCount   number of CPU execution samples gathered in mod code during boot
 * @param cpuPercentOfBoot percentage of total sampled startup CPU time
 * @param topStartupMethod highest-frequency startup method signature
 */
public record ModStartupContribution(
        String modId,
        String displayName,
        long cpuSampleCount,
        double cpuPercentOfBoot,
        String topStartupMethod
) {
    public ModStartupContribution {
        Objects.requireNonNull(modId, "modId cannot be null");
        if (displayName == null) displayName = modId;
        if (topStartupMethod == null) topStartupMethod = "Unknown";
    }
}
