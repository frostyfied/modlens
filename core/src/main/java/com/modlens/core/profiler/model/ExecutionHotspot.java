package com.modlens.core.profiler.model;

import java.util.Objects;

/**
 * An identified execution hotspot aggregated from CPU sampling events.
 *
 * @param method          the sampled method
 * @param sampleCount     number of execution samples hitting this method
 * @param percentOfTotal  percentage of all sampled frames in the session
 * @param attributedModId mod ID attributed as owner of this class/method
 * @param isModCode       true if attributed to a third-party mod, false if vanilla/loader
 */
public record ExecutionHotspot(
        MethodRef method,
        long sampleCount,
        double percentOfTotal,
        String attributedModId,
        boolean isModCode
) {
    public ExecutionHotspot {
        Objects.requireNonNull(method, "method cannot be null");
        Objects.requireNonNull(attributedModId, "attributedModId cannot be null");
    }
}
